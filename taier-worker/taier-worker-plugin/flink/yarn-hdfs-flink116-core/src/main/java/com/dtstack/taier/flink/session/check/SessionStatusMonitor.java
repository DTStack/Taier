/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dtstack.taier.flink.session.check;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.base.filesystem.FilesystemManager;
import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.flink.session.client.SessionClientManager;
import com.dtstack.taier.flink.util.FlinkUtil;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.pluginapi.http.PoolHttpClient;
import com.google.common.collect.Lists;
import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.api.common.JobID;
import org.apache.flink.api.common.JobStatus;
import org.apache.flink.client.ClientUtils;
import org.apache.flink.client.program.PackagedProgram;
import org.apache.flink.client.program.PackagedProgramUtils;
import org.apache.flink.client.program.ProgramMissingJobException;
import org.apache.flink.configuration.CheckpointingOptions;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.JobManagerOptions;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.jobgraph.SavepointRestoreSettings;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.apache.hadoop.service.Service;
import org.apache.hadoop.yarn.api.records.ApplicationId;
import org.apache.hadoop.yarn.api.records.ApplicationReport;
import org.apache.hadoop.yarn.api.records.YarnApplicationState;
import org.apache.hadoop.yarn.conf.YarnConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * session 常驻守护线程：跟踪 yarn 应用状态、以探测作业验证 session 可用性，
 * 不健康时按 leader 身份与重试策略重建 session
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class SessionStatusMonitor implements Runnable {

    private static final Logger LOG = LoggerFactory.getLogger(SessionStatusMonitor.class);

    /**
     * 检查时间不需要太频繁，默认10s/次
     */
    private static final Integer CHECK_INTERVAL = 10 * 1000;

    /** 重试间隔，随重试次数退避，避免频繁拉起加重集群负担 */
    private volatile Integer retryWait = 20 * 1000;

    /** 已重试次数，用于退避与限制非 leader 的重试频率 */
    private AtomicInteger retryNum = new AtomicInteger(0);

    /** 监控线程运行开关，停服时置 false 让循环退出 */
    private AtomicBoolean run = new AtomicBoolean(true);

    /** 所属 session 管理器，重建与查询状态都回调它 */
    private SessionClientManager sessionClientDeployer;

    /** 探测频率与健康状态的控制信息 */
    private SessionCheckInfo sessionCheckInfo;

    /** 上一次观测到的应用状态，用于只在状态变化时打日志 */
    private YarnApplicationState lastAppState;

    /** 本轮部署起始时间，用于判断是否长时间停留在非 RUNNING 状态 */
    private long startTime = System.currentTimeMillis();

    /** 已提示过的缺失探测 jar 路径，避免每轮探测都打印同一条告警 */
    private volatile String missingCheckJarWarned;

    /** 用于解析探测作业 jar 位置与资源，仅本地路径场景 */
    private FilesystemManager fileSystemManager;

    public SessionStatusMonitor(SessionClientManager sessionClient) {
        this.sessionClientDeployer = sessionClient;
        this.lastAppState = YarnApplicationState.NEW;
        this.sessionCheckInfo = new SessionCheckInfo(sessionClient.getFlinkConfig().getCheckSubmitJobGraphInterval(), sessionClient.getSessionHealthInfo());
        //查找本地路径
        this.fileSystemManager = new FilesystemManager(null, null);
    }

    /** 主循环：健康时校验状态，不健康时按退避策略重建；每轮结束刷新一次选主结果 */
    @Override
    public void run() {
        while (run.get()) {
            try {
                KerberosUtils.login(sessionClientDeployer.getFlinkConfig(), () -> {
                    try {
                        // 健康状态分两条支路：健康则校验 yarn 应用与 session 可用性，不健康则重建
                        if (sessionCheckInfo.sessionHealthInfo.getSessionState()) {
                            if (sessionClientDeployer.getYarnClient().isInState(Service.STATE.STARTED)) {
                                ApplicationId applicationId = sessionClientDeployer.getClusterClient().getClusterId();
                                ApplicationReport applicationReport = sessionClientDeployer.getYarnClient().getApplicationReport(applicationId);
                                YarnApplicationState appState = applicationReport.getYarnApplicationState();
                                switch (appState) {
                                    // 应用已终止说明 session 没了，标记不健康交给下一轮重建
                                    case FAILED:
                                    case KILLED:
                                    case FINISHED:
                                        LOG.error("-------Flink yarn-session appState:{}, prepare to stop Flink yarn-session client ----", appState);
                                        sessionCheckInfo.sessionHealthInfo.unHealthy();
                                        break;
                                    case RUNNING:
                                        if (lastAppState != appState) {
                                            // 当 session 重启成功后 重置 retry次数
                                            retryNum.set(0);
                                            LOG.info("YARN application has been deployed successfully. reset retry_num to {} and retry_wait to {}.", retryNum.get(), retryWait);
                                        }
                                        // 只有 leader 负责探测，且由 doCheck 控制频率，避免频繁占用队列资源
                                        if (sessionClientDeployer.getIsLeader().get() && sessionCheckInfo.doCheck()) {
                                            probeSessionHealth();
                                        }
                                        break;
                                    default:
                                        // NEW/ACCEPTED 等中间态：仅提示部署耗时，不做健康判定
                                        if (appState != lastAppState) {
                                            LOG.info("Deploying cluster, current state " + appState);
                                        }
                                        if (System.currentTimeMillis() - startTime > 60000) {
                                            LOG.info("Deployment took more than 60 seconds. Please check if the requested resources are available in the YARN cluster");
                                        }
                                }
                                lastAppState = appState;
                            } else {
                                LOG.error("Yarn client is no longer in state STARTED, prepare to stop Flink yarn-session client.");
                                sessionCheckInfo.sessionHealthInfo.unHealthy();
                            }
                        } else {
                            // 不健康时先按退避策略重建，再等待一段时间让新 session 启动
                            retry();
                            Thread.sleep(retryWait);
                        }
                    } catch (Throwable e) {
                        LOG.error("YarnAppStatusMonitor check error:", e);
                        sessionCheckInfo.sessionHealthInfo.unHealthy();
                    }
                    return null;
                }, sessionClientDeployer.getHadoopConfig().getYarnConfiguration());
            } catch (Throwable t) {
                LOG.error("YarnAppStatusMonitor check error:", t);
            } finally {
                try {
                    // 每轮结束前固定停顿，并刷新一次选主结果，便于 leader 故障后其他节点接管
                    Thread.sleep(CHECK_INTERVAL);
                    sessionClientDeployer.flushRole();
                    LOG.info("Current SessionAppName is "+ sessionClientDeployer.getSessionAppNameSuffix() +" and Current role is : "+ (sessionClientDeployer.getIsLeader().get() ? "Leader": "Follower"));
                } catch (Exception e) {
                    LOG.error("", e);
                }
            }
        }
    }

    /** 主动探测 session 可用性，连续失败 3 次判定异常；探测 jar 缺失时跳过，避免误杀健康 session */
    private void probeSessionHealth() {
        if (!isSessionCheckJarAvailable()) {
            return;
        }
        int checked = 0;
        boolean checkRs = checkJobGraphWithStatus();
        // 探测失败可能是瞬时抖动，间隔 1 分钟重试，连续 3 次失败才判定 session 异常
        while (!checkRs) {
            if (checked++ >= 3) {
                LOG.error("Health check  failed exceeded 3 times, prepare to stop Flink yarn-session client");
                sessionCheckInfo.sessionHealthInfo.unHealthy();
                return;
            }
            try {
                Thread.sleep(6L * CHECK_INTERVAL);
            } catch (Exception e) {
                LOG.error("", e);
            }
            checkRs = checkJobGraphWithStatus();
        }
        //健康，则重置
        sessionCheckInfo.sessionHealthInfo.healthy();
    }

    /** 探测 jar 是否存在；同一路径只提示一次，恢复后再次缺失会重新提示 */
    private boolean isSessionCheckJarAvailable() {
        String jarPath = resolveSessionCheckJarPath();
        if (new File(jarPath).isFile()) {
            missingCheckJarWarned = null;
            return true;
        }
        if (!jarPath.equals(missingCheckJarWarned)) {
            missingCheckJarWarned = jarPath;
            LOG.warn("Session check jar not found: {}. Skip proactive session probe and rely on yarn application state only. "
                    + "Build taier-worker-plugin.flink.common (dt-flink-check.jar) or configure sessionCheckJarPath.", jarPath);
        }
        return false;
    }

    /** 探测 jar 绝对路径：配置为目录，相对路径基于工作目录解析；启动期校验复用同一方法 */
    public static String resolveSessionCheckJarPath(FlinkConfig flinkConfig) {
        String configured = flinkConfig.getSessionCheckJarPath();
        File checkDir = new File(configured);
        if (!checkDir.isAbsolute()) {
            checkDir = new File(ConfigConstant.USER_DIR, configured);
        }
        return new File(checkDir, ConfigConstant.SESSION_CHECK_JAR_NAME).getPath();
    }

    private String resolveSessionCheckJarPath() {
        return resolveSessionCheckJarPath(sessionClientDeployer.getFlinkConfig());
    }

    /** 提交一个短生命周期探测作业，跑通即说明 session 可正常调度；超过 5 分钟未结束则取消并判定异常 */
    private boolean checkJobGraphWithStatus() {
        boolean checkResult = false;
        try {
            JobExecutionResult executionResult = submitCheckedJobGraph();
            if (null != executionResult) {
                final long startTime = System.currentTimeMillis();
                TaskStatus lastAppState = TaskStatus.SUBMITTING;
                // 轮询探测作业状态：跑完即证明 session 可正常调度，失败或超时判定为不健康
                loop:
                while (true) {
                    TaskStatus jobStatus = TaskStatus.SUBMITTING;
                    try {
                        String reqUrl = sessionClientDeployer.getClusterClient().getWebInterfaceURL() + "/jobs/" + executionResult.getJobID().toString();
                        String response = PoolHttpClient.get(reqUrl);
                        if (response != null) {
                            JSONObject statusJson = JSON.parseObject(response);
                            String status = statusJson.getString("state");
                            jobStatus = TaskStatus.getTaskStatus(status.toUpperCase());
                        }
                    } catch (Exception e) {
                        LOG.warn("Fetch session check job status failed from http request. ", e);
                        // exists some miscalculation，should confirm again by cluster client.
                        // REST 可能尚未就绪，改用 clusterClient 再确认一次，避免误判
                        try {
                            CompletableFuture<JobStatus> status = sessionClientDeployer.getClusterClient().getJobStatus(executionResult.getJobID());
                            JobStatus temp_status = status.get();
                            jobStatus = TaskStatus.getTaskStatus(temp_status.toString());
                        } catch (InterruptedException| ExecutionException ex) {
                            LOG.error("Fetch session check job status failed by cluster client.", ex);
                            jobStatus = TaskStatus.FAILED;
                        }
                    }
                    if (null == jobStatus) {
                        checkResult = false;
                        break;
                    }

                    LOG.info("JobID: {} status: {}", executionResult.getJobID(), jobStatus);
                    switch (jobStatus) {
                        case FAILED:
                            LOG.info("YARN Session Job is failed.");
                            checkResult = false;
                            break loop;
                        case FINISHED:
                            LOG.info("YARN Session Job has been finished successfully.");
                            checkResult = true;
                            break loop;
                        default:
                            // 运行中：超过 5 分钟仍未结束说明 session 调度异常，主动取消防止探测作业长期占用 slot
                            if (jobStatus != lastAppState) {
                                LOG.info("Yarn Session Job, current state " + jobStatus);
                            }
                            long cost = System.currentTimeMillis() - startTime;
                            if (cost > 60000 && cost < 300000) {
                                LOG.info("Yarn Session Job took more than 60 seconds.");
                            } else if (cost > 300000){
                                LOG.info("Yarn Session Job took more than 300 seconds.");
                                // cancel this job.
                                try {
                                    sessionClientDeployer.getClusterClient().cancel(executionResult.getJobID());
                                } catch (Exception e) {
                                    LOG.warn("Cancel Session Job Failed.", e);
                                }
                                checkResult = false;
                                break loop;
                            }

                    }
                    lastAppState = jobStatus;
                    Thread.sleep(3000);
                }
                // 探测作业会留下 checkpoint/archive 目录，结束即清理
                deleteJobDir(executionResult.getJobID());
            }
        } catch (Exception e) {
            LOG.error("Session check job failed: submit or status query error.", e);
            checkResult = false;
        }
        return checkResult;
    }

    /** 清理探测作业在 hdfs 上产生的 checkpoint 与 archive，避免占用存储 */
    private void deleteJobDir(JobID jobId) {
        String checkpointsDir =
                sessionClientDeployer.getFlinkConfiguration().getString(
                        CheckpointingOptions.CHECKPOINTS_DIRECTORY);
        String archiveDir =
                sessionClientDeployer.getFlinkConfiguration().getString(
                        JobManagerOptions.ARCHIVE_DIR);
        String jobIdHex = jobId.toHexString();
        String checkpointsPath =
                new org.apache.flink.core.fs.Path(checkpointsDir, jobIdHex).toString();
        deleteHdfsDir(checkpointsPath);
        String archivePath = new org.apache.flink.core.fs.Path(archiveDir, jobIdHex).toString();
        deleteHdfsDir(archivePath);
    }

    /** 目录不存在视为已清理，删除失败仅记录日志不影响主流程 */
    private void deleteHdfsDir(String remotePath) {
        YarnConfiguration yarnConf = sessionClientDeployer.getHadoopConfig().getYarnConfiguration();
        try {
            FileSystem fs = FileSystem.get(yarnConf);
            Path appRemotePath = new Path(remotePath);
            if (fs.exists(appRemotePath)) {
                fs.delete(appRemotePath, true);
            }
        } catch (IOException e) {
            LOG.error("", e);
        }
    }

    /** 非 leader 或重试次数超限后降频重试，避免多节点同时拉起 session */
    private synchronized void retry() {

        int tempNum = retryNum.incrementAndGet();

        //if temp_num exceeded max retry num. leader monitor thread will retry every 5 times.
        // 超过最大重试次数后 leader 降频为每 5 轮重建一次，避免持续失败时反复拉起拖垮集群
        if (tempNum > sessionClientDeployer.getFlinkConfig().getSessionRetryNum()
                && sessionClientDeployer.getIsLeader().get()
                && (tempNum % 5 != 0)) {
            return;
        }

        //重试
        try {
            LOG.warn("ThreadName : {} retry times is {}", Thread.currentThread().getName(), tempNum);
            LOG.warn("----{} retry Flink yarn-session client ----", tempNum);
            // 由 engine 管控的 session 才需要先停再起；外部托管的 session 只重新 retrieve
            if(sessionClientDeployer.getIsLeader().get() && sessionClientDeployer.getFlinkConfig().getSessionStartAuto()){
                stopFlinkYarnSession();
            }
            // 重置计时与观测状态，让下一轮按“新部署”重新判断
            startTime = System.currentTimeMillis();
            this.lastAppState = YarnApplicationState.NEW;
            this.sessionClientDeployer.startAndGetSessionClusterClient();

        } catch (Exception e) {
            LOG.error("", e);
        }
    }

    /** 重建前彻底停掉旧 session：关闭客户端、杀掉未退出的应用并清理其 hdfs 上的运行目录 */
    private void stopFlinkYarnSession() {
        if (sessionClientDeployer.getClusterClient() != null) {
            LOG.info("------- Flink yarn-session client shutdownCluster. ----");
            sessionClientDeployer.getClusterClient().shutDownCluster();
            LOG.info("------- Flink yarn-session client shutdownCluster over. ----");

            try {
                LOG.info("------- Flink yarn-session client shutdown ----");
                sessionClientDeployer.getClusterClient().close();
                LOG.info("------- Flink yarn-session client shutdown over. ----");
            } catch (Exception ex) {
                LOG.error("[SessionClientFactory] Could not properly shutdown cluster client.", ex);
            }
        }

        try {
            // shutDownCluster 未必能真正结束应用（如已失联），再从 yarn 侧补一刀
            Configuration newConf = new Configuration(sessionClientDeployer.getFlinkConfiguration());
            ApplicationId applicationId = sessionClientDeployer.acquireAppIdAndSetClusterId(newConf);
            if (applicationId != null) {
                LOG.info("------- Flink yarn-session application kill. ----");
                sessionClientDeployer.getYarnClient().killApplication(applicationId);
                LOG.info("------- Flink yarn-session application kill over. ----");
            } else {
                LOG.info("------- Flink yarn-session compatible application not exist. ----");
            }
            // 清理 hdfs 上该应用的运行目录，否则同名重建后会残留旧的任务文件
            YarnConfiguration yarnConf = sessionClientDeployer.getHadoopConfig().getYarnConfiguration();
            FileSystem fs = FileSystem.get(yarnConf);
            Path homeDir = fs.getHomeDirectory();
            ApplicationId clusterId = sessionClientDeployer.getClusterId();
            if (clusterId != null) {
                Path appRemotePath = new Path(String.format("%s/.flink/%s", homeDir, clusterId));
                if (fs.exists(appRemotePath)) {
                    fs.delete(appRemotePath, true);
                }
            }

        } catch (Exception ex) {
            LOG.error("[SessionClientFactory] Could not properly shutdown cluster client.", ex);
        }
    }

    /** 供外部（如停服）停止监控循环 */
    public void setRun(boolean run) {
        this.run = new AtomicBoolean(run);
    }

    /** 构建并提交 session 探测作业，作业本身只做一次连通性验证，不承载业务逻辑 */
    private JobExecutionResult submitCheckedJobGraph() throws Exception {
        List<URL> classPaths = Lists.newArrayList();
        String jarPath = resolveSessionCheckJarPath();
        LOG.debug("The session check jar is in : " + jarPath);
        String mainClass = ConfigConstant.SESSION_CHECK_MAIN_CLASS;
        // 把 checkpoint 目录传给探测作业，便于其写出的状态能被统一清理
        String checkpoint = sessionClientDeployer.getFlinkConfiguration().getString(CheckpointingOptions.CHECKPOINTS_DIRECTORY);
        String[] programArgs = {checkpoint};

        PackagedProgram packagedProgram = FlinkUtil.buildProgram(jarPath, classPaths,
                null, mainClass, programArgs, SavepointRestoreSettings.none(), sessionClientDeployer.getFlinkConfiguration(), fileSystemManager);
        JobGraph jobGraph = PackagedProgramUtils.createJobGraph(packagedProgram, sessionClientDeployer.getFlinkConfiguration(), 1, false);
        JobExecutionResult result = ClientUtils.submitJob(sessionClientDeployer.getClusterClient(), jobGraph, 1, TimeUnit.MINUTES);

        if (null == result) {
            throw new ProgramMissingJobException("No JobSubmissionResult returned, please make sure you called " +
                    "ExecutionEnvironment.execute()");
        }
        LOG.info("Checked Program submitJob finished, Job with JobID:{} .", result.getJobID());
        return result.getJobExecutionResult();
    }


}