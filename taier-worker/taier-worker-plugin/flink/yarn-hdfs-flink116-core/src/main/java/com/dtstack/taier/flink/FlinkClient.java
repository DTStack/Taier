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

package com.dtstack.taier.flink;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.base.filesystem.FilesystemManager;
import com.dtstack.taier.base.util.HadoopUtils;
import com.dtstack.taier.base.util.HttpClientUtil;
import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.flink.base.enums.ClusterMode;
import com.dtstack.taier.flink.client.AbstractClientManager;
import com.dtstack.taier.flink.client.ClientManagerBuilder;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.config.PluginConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.flink.constant.ErrorMessageConstant;
import com.dtstack.taier.flink.info.resource.FlinkPerJobResourceInfo;
import com.dtstack.taier.flink.info.resource.FlinkSessionResourceInfo;
import com.dtstack.taier.flink.info.resource.TaskManagerInfo;
import com.dtstack.taier.flink.perjob.client.PerJobClientManager;
import com.dtstack.taier.flink.util.ApplicationWSParser;
import com.dtstack.taier.flink.util.FileParserHelper;
import com.dtstack.taier.flink.util.FileUtil;
import com.dtstack.taier.flink.util.FlinkUtil;
import com.dtstack.taier.flink.util.JobGraphBuildUtil;
import com.dtstack.taier.pluginapi.JarFileInfo;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.client.AbstractClient;
import com.dtstack.taier.pluginapi.constrant.JobResultConstant;
import com.dtstack.taier.pluginapi.enums.EDeployMode;
import com.dtstack.taier.pluginapi.enums.EJobType;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.pluginapi.exception.ExceptionUtil;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.pluginapi.http.PoolHttpClient;
import com.dtstack.taier.pluginapi.pojo.CheckResult;
import com.dtstack.taier.pluginapi.pojo.JobResult;
import com.dtstack.taier.pluginapi.pojo.JudgeResult;
import com.dtstack.taier.pluginapi.util.DtStringUtil;
import com.dtstack.taier.pluginapi.util.PublicUtil;
import com.dtstack.taier.pluginapi.util.UrlUtil;
import com.google.common.base.Preconditions;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.io.Charsets;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.math3.util.Pair;
import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.api.common.JobID;
import org.apache.flink.client.ClientUtils;
import org.apache.flink.client.deployment.ClusterSpecification;
import org.apache.flink.client.program.ClusterClient;
import org.apache.flink.client.program.PackagedProgram;
import org.apache.flink.client.program.PackagedProgramUtils;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.CoreOptions;
import org.apache.flink.core.execution.SavepointFormatType;
import org.apache.flink.configuration.JobManagerOptions;
import org.apache.flink.configuration.ResourceManagerOptions;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.jobgraph.SavepointRestoreSettings;
import org.apache.flink.yarn.YarnClusterDescriptor;
import org.apache.hadoop.yarn.api.records.ApplicationId;
import org.apache.hadoop.yarn.api.records.ApplicationReport;
import org.apache.hadoop.yarn.api.records.FinalApplicationStatus;
import org.apache.hadoop.yarn.api.records.YarnApplicationState;
import org.apache.hadoop.yarn.conf.YarnConfiguration;
import org.apache.hadoop.yarn.exceptions.YarnException;
import org.apache.hadoop.yarn.util.ConverterUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Flink 计算插件入口，屏蔽 PerJob/Session/Standalone 三种部署模式差异，
 * 对上层统一提供任务提交、状态查询、日志拉取与资源校验能力
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class FlinkClient extends AbstractClient {

    static final Logger LOG = LoggerFactory.getLogger(FlinkClient.class);

    /** 控制台下发的插件参数反序列化结果，插件内部一切行为以此为准 */
    private FlinkConfig flinkConfig;

    /** 控制台原始插件参数，需原样透传给 Flink 引擎（如资源、并行度等） */
    private Properties flinkExtProp;

    /** chunjun 核心包位置、插件加载方式等提交期参数 */
    private PluginConfig pluginConfig;

    /** 当前集群模式对应的客户端管理器，提交、查状态、取日志都经它拿到集群连接 */
    private AbstractClientManager clientManager;

    /** 按协议（hdfs/http/local）下载任务依赖的 jar 与资源文件 */
    private FilesystemManager filesystemManager;

    /** 任务工作目录 -> 本次提交下载的 jar 列表，供 submitSqlJobForStream 拼 -addjar 参数 */
    private final Map<String, List<String>> cacheFile = Maps.newConcurrentMap();

    /** 判定任务已终止，终止后 REST 接口失效，需改从 job archive 读取状态与日志 */
    private final static Predicate<TaskStatus> IS_END_STATUS =
            status -> TaskStatus.getStoppedStatus().contains(status.getStatus())
                    || TaskStatus.NOTFOUND.equals(status);


    /** 初始化配置，并按集群模式构建对应的客户端管理器 */
    @Override
    public void init(Properties pluginInfo) throws Exception {
        LOG.info("==> init Flink client");
        flinkExtProp = pluginInfo;
        flinkConfig = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(flinkExtProp),
                FlinkConfig.class);

        pluginConfig = PluginConfig.newInstance(flinkConfig);
        // Planner 和 Chunjun Main 共享 Worker 层加载的 Chunjun FactoryUtil。
        FlinkUtil.fillFlinkxToClassLoader(pluginConfig);

        clientManager = ClientManagerBuilder
                .newInstance(flinkConfig, flinkExtProp)
                .build();
        filesystemManager = new FilesystemManager(
                clientManager.getHadoopConfig().getCoreConfiguration(),
                flinkConfig.getSftpConf());
        LOG.info("<== init Flink client");
    }

    /**
     * 提交前把 SQL 中的 add jar/add file 远程文件拉到本地任务目录，并从 SQL 中剔除这些语句
     * */
    @Override
    protected void beforeSubmitFunc(JobClient jobClient) {
        LOG.info("Job[{}] submit before", jobClient.getJobId());
        String sql = jobClient.getSql();
        List<String> sqlArr = DtStringUtil.splitIgnoreQuota(sql, ';');
        if (sqlArr.size() == 0) {
            return;
        }

        List<String> sqlList = Lists.newArrayList(sqlArr);
        // 用迭代器遍历，便于在识别出资源声明后直接从 SQL 中剔除该语句
        Iterator<String> sqlIterator = sqlList.iterator();
        List<String> fileList = Lists.newArrayList();

        // 工作目录按任务 + 线程隔离，避免并发提交的任务互相覆盖下载文件
        String taskWorkspace = FlinkUtil.getTaskWorkspace(jobClient.getJobId());
        while (sqlIterator.hasNext()) {
            String tmpSql = sqlIterator.next();
            // handle add jar statements and comment statements on the same line
            tmpSql = FileParserHelper.handleSql(tmpSql);
            if (FileParserHelper.verifyResource(tmpSql)) {
                sqlIterator.remove();
                // add file 只需落到 resource 目录，随后作为 ship 文件随作业上传
                String localResourceDir = taskWorkspace + ConfigConstant.SP + "resource";

                if (!new File(localResourceDir).exists()) {
                    boolean succeed = new File(localResourceDir).mkdirs();
                    if (!succeed) {
                        throw new PluginDefineException(
                                jobClient.getJobType() + " failed to create directory of " + localResourceDir);
                    }
                }

                File resourceFile = FileParserHelper.getResourceFile(tmpSql);
                String resourceFileName = FileParserHelper.getResourceFileName(tmpSql);

                String remoteFile = resourceFile.getAbsolutePath();
                String localFile = localResourceDir + ConfigConstant.SP + resourceFileName;
                //download file and close
                File downloadFile = filesystemManager.downloadFile(remoteFile, localFile);
                LOG.info("Download Resource File : " + downloadFile.getAbsolutePath());
            } else if (FileParserHelper.verifyJar(tmpSql)) {
                sqlIterator.remove();
                JarFileInfo jarFileInfo = FileParserHelper.parseJarFile(tmpSql);
                String addFilePath = jarFileInfo.getJarPath();

                String tmpJarDir = taskWorkspace + ConfigConstant.SP + "jar";
                if (!new File(tmpJarDir).exists()) {
                    boolean succeed = new File(tmpJarDir).mkdirs();
                    if (!succeed) {
                        throw new PluginDefineException(
                                jobClient.getJobType() + " failed to create directory of " + tmpJarDir);
                    }
                }

                File jarFile;
                try {
                    jarFile = FlinkUtil.downloadJar(addFilePath, tmpJarDir, filesystemManager, false);
                    LOG.info("Download Resource File : " + jarFile.getAbsolutePath());
                } catch (Exception e) {
                    throw new PluginDefineException(
                            jobClient.getJobId() + " failed",
                            e);
                }

                // 记录本地落地的 jar，SQL 任务后续要以 -addjar 形式传给 chunjun
                fileList.add(jarFile.getAbsolutePath());

                //更改路径为本地路径
                jarFileInfo.setJarPath(jarFile.getAbsolutePath());

                if (jobClient.getJobType() == EJobType.SQL) {
                    // SQL 任务允许多个附件 jar，逐一收集即可
                    jobClient.addAttachJarInfo(jarFileInfo);
                } else {
                    //非sql任务只允许提交一个附件包
                    jobClient.setCoreJarInfo(jarFileInfo);
                    break;
                }
            }
        }

        // 下载结果按工作目录缓存给提交阶段使用；SQL 回写为剔除资源声明后的内容
        cacheFile.put(taskWorkspace, fileList);
        String newSql = String.join(";", sqlList);
        jobClient.setSql(newSql);
    }

    /**
     * 按任务类型分发提交，整个提交过程统一包裹 Kerberos 认证
     * */
    @Override
    protected JobResult processSubmitJobWithType(JobClient jobClient) {
        try {
            return KerberosUtils.login(flinkConfig, () -> {
                try {
                    JobResult jobResult;
                    switch (jobClient.getJobType()) {
                        case MR: {
                            jobResult = submitJarJob(jobClient);
                            break;
                        }
                        case SQL: {
                            jobResult = submitSqlJob(jobClient);
                            break;
                        }
                        case SYNC: {
                            jobResult = submitSyncJob(jobClient);
                            break;
                        }
                        default: {
                            throw new PluginDefineException("FlinkTask:" + jobClient.getJobId() + " use no support jobType of " + jobClient.getJobType());
                        }
                    }
                    if (jobResult != null) {
                        LOG.info("taskId: {}, submit job success, result: {}", jobClient.getJobId(), jobResult);
                    }
                    return jobResult;
                } catch (Exception e) {
                    throw new PluginDefineException(e);
                }
            }, clientManager.getHadoopConfig().getYarnConfiguration());
        } catch (Exception e) {
            String errMsg = jobClient.getJobId() + " submit job error";
            throw new PluginDefineException(errMsg, e);
        }
    }

    /** SQL 任务提交入口；已提交成功过的任务直接复用 engineTaskId，避免重复提交产生多实例 */
    private JobResult submitSqlJob(JobClient jobClient) throws IOException {
        // 已有 engineTaskId 且作业仍在运行，说明是重试提交，直接返回原结果避免起两个实例
        if (StringUtils.isNotBlank(jobClient.getEngineTaskId())) {
            if (existsJobOnFlink(jobClient.getEngineTaskId())) {
                return JobResult.createSuccessResult(jobClient.getEngineTaskId());
            }
        }
        switch (jobClient.getComputeType()) {
            case BATCH:
                return submitSqlJobForBatch(jobClient);
            case STREAM:
                return submitSqlJobForStream(jobClient);
            default:
                throw new UnsupportedOperationException(
                        jobClient.getJobId() + " Unsupported compute type : " + jobClient.getComputeType());
        }
    }

    /** 当前版本只支持流式 SQL，批模式直接拒绝以免产生不可控的短生命周期集群 */
    private JobResult submitSqlJobForBatch(JobClient jobClient) {
        throw new UnsupportedOperationException(jobClient.getJobId() + ": Batch flink sql is not supported");
    }

    /** 流式 SQL 交给 chunjun core 包执行，附件 jar 通过 -addjar 参数透传给程序 */
    private JobResult submitSqlJobForStream(JobClient jobClient) throws IOException {
        String taskWorkspace = FlinkUtil.getTaskWorkspace(jobClient.getJobId());
        List<String> attachJarLists = cacheFile.get(taskWorkspace);
        List<String> programArgs = pluginConfig.buildProgramArgs(jobClient);
        List<URL> attachJarUrls = Lists.newArrayList();
        if (!CollectionUtils.isEmpty(attachJarLists)) {
            // -addjar 的值是列表序列化后的字符串，必须编码，否则路径中的特殊字符会破坏参数切分
            programArgs.add("-addjar");
            programArgs.add(URLEncoder.encode(
                    PublicUtil.objToString(attachJarLists),
                    Charsets.UTF_8.name()));

            // 本地构建 JobGraph 时同样需要这些 jar，否则运行期找不到用户类
            attachJarUrls = attachJarLists.stream().map(k -> {
                try {
                    return new File(k).toURL();
                } catch (MalformedURLException e) {
                    throw new PluginDefineException(
                            jobClient.getJobId() + " failed",
                            e);
                }
            }).collect(Collectors.toList());
        }

        jobClient.setCoreJarInfo(pluginConfig.getCoreJarInfo());
        return submitJobWithJar(jobClient,
                attachJarUrls,
                programArgs);
    }

    /** 数据同步任务同样由 chunjun core 包执行，区别仅在于 programArgs 由 sync 配置拼装 */
    private JobResult submitSyncJob(JobClient jobClient) throws IOException {
        jobClient.setCoreJarInfo(pluginConfig.getCoreJarInfo());
        return submitJobWithJar(jobClient,
                Lists.newArrayList(),
                pluginConfig.buildProgramArgs(jobClient));
    }

    /** 用户自研 jar 任务：核心 jar 与参数均由任务自身提供，此处不做任何加工 */
    private JobResult submitJarJob(JobClient jobClient) {
        return submitJobWithJar(jobClient,
                Lists.newArrayList(),
                Lists.newArrayList());
    }

    /** 统一提交逻辑，按集群模式区分 PerJob 与 Session 两条路径，并把 JobGraph 元信息回传控制台 */
    private JobResult submitJobWithJar(JobClient jobClient, List<URL> classPaths, List<String> programArgList) {
        JarFileInfo jarFileInfo = jobClient.getCoreJarInfo();
        Preconditions.checkNotNull(jarFileInfo, "submit need to add jar operator.");
        String jarPath = jarFileInfo.getJarPath();
        //如果jar包里面未指定mainclass,需要设置该参数
        String entryPointClass = jarFileInfo.getMainClass();
        Preconditions.checkNotNull(jarPath, "core jar path is null.");
        String args = jobClient.getClassArgs();
        if (StringUtils.isNotBlank(args)) {
            programArgList.addAll(DtStringUtil.splitIgnoreQuota(args, ' '));
        }

        SavepointRestoreSettings savepointRestoreSettings = FlinkUtil.buildSavepointSetting(jobClient);
        String[] programArgs = programArgList.toArray(new String[programArgList.size()]);

        PackagedProgram packagedProgram = null;
        JobGraph jobGraph;
        Pair<String, String> runResult;

        try {
            // 两条路径最终都要产出 jobGraph：PerJob 由集群端构建，Session 需在本地先构建再提交
            ClusterMode clusterMode = ClusterMode.getClusteMode(flinkConfig.getClusterMode());
            if (ClusterMode.isPerjob(clusterMode)) {
                // perjob 模式延后创建 PackagedProgram
                ClusterSpecification clusterSpecification = FlinkUtil.createClusterSpecification(
                        clientManager.getFlinkConfiguration(),
                        jobClient.getApplicationPriority(),
                        jobClient.getConfProperties(),
                        flinkExtProp);
                clusterSpecification.setClassPaths(classPaths);
                clusterSpecification.setEntryPointClass(entryPointClass);
                clusterSpecification.setJarFile(new File(jarPath));
                clusterSpecification.setSpSetting(savepointRestoreSettings);
                clusterSpecification.setProgramArgs(programArgs);
                clusterSpecification.setCreateProgramDelay(true);
                // 1.16 dt 版的 ClusterSpecification 不再提供 setYarnConfiguration：
                // YarnConfiguration 由 createPerJobClusterDescriptor() 在构造 YarnClusterDescriptor 时传入

                LOG.info("--------taskId: {} run by PerJob mode-----", jobClient.getJobId());
                runResult = runJobByPerJob(clusterSpecification, jobClient);
                jobGraph = clusterSpecification.getJobGraph();
                packagedProgram = clusterSpecification.getProgram();
            } else {
                packagedProgram = FlinkUtil.buildProgram(jarPath,
                        classPaths,
                        jobClient.getJobType(),
                        entryPointClass,
                        programArgs, savepointRestoreSettings, clientManager.getFlinkConfiguration(), filesystemManager);
                jobGraph = PackagedProgramUtils.createJobGraph(
                        packagedProgram,
                        clientManager.getFlinkConfiguration(),
                        FlinkUtil.getJobParallelism(jobClient.getConfProperties()),
                        false);
                clearClassPathShipFileLoadMode(packagedProgram);

                LOG.info("--------taskId: {} run by Session mode-----", jobClient.getJobId());
                runResult = runJobBySession(jobGraph);
            }

            JobResult jobResult = JobResult.createSuccessResult(runResult.getSecond(), runResult.getFirst());
            // set jobgraph
            jobResult.setExtraData(JobResultConstant.JOB_GRAPH, JobGraphBuildUtil.buildLatencyMarker(jobGraph));
            // set checkpointInterval
            // 未开启 checkpoint 时 interval 取 Long.MAX_VALUE，回传控制台前归一化为 0
            long checkpointInterval = jobGraph.getCheckpointingSettings().getCheckpointCoordinatorConfiguration().getCheckpointInterval();
            checkpointInterval = checkpointInterval >= Long.MAX_VALUE ? 0 : checkpointInterval;
            jobResult.setExtraData(JobResultConstant.FLINK_CHECKPOINT, String.valueOf(checkpointInterval));

            // set job archive path
            jobResult.setExtraData(JobResultConstant.ARCHIVE, clientManager.getFlinkConfiguration().get(JobManagerOptions.ARCHIVE_DIR));

            return jobResult;
        } catch (Throwable e) {
            return JobResult.createErrorResult(e);
        } finally {
            if (packagedProgram != null) {
                // 只清理临时解压目录，不关闭 userCodeClassLoader：
                // 开启 classloader.dtstack-cache 时该 loader 在进程级缓存中复用，关闭会污染缓存
                packagedProgram.deleteExtractedLibraries();
            }
        }
    }

    /**
     * judge whether the same engineJobId job in running status
     */
    private boolean existsJobOnFlink(String engineJobId) {
        TaskStatus taskStatus = getJobStatus(JobIdentifier.createInstance(engineJobId, null, null));
        if (taskStatus == null) {
            return false;
        }
        return taskStatus == TaskStatus.RUNNING;
    }

    /**
     * perjob 模式提交任务,提交完毕后会缓存 ClusterClient
     */
    private Pair<String, String> runJobByPerJob(ClusterSpecification clusterSpecification, JobClient jobClient) throws Exception {
        PerJobClientManager clientManager = (PerJobClientManager) this.clientManager;
        try (
                YarnClusterDescriptor descriptor = clientManager.createPerJobClusterDescriptor(jobClient);
        ) {
            // 先清理同名的历史应用，避免重跑时出现两个同名应用争抢队列资源
            clientManager.deleteTaskIfExist(jobClient);
            // createProgramDelay=true 时 jobGraph 由 YarnClusterDescriptor 内部按
            // ClusterSpecification 的 jar/entryPoint/args 现场构建，此处只需给一个占位 JobGraph。
            // 1.16 起 JobGraph 必须显式指定 jobName，该 name 不会生效，
            // 真实作业名由 descriptor 重建的 JobGraph 决定（来自用户代码的
            // StreamGraph 或 pipeline.name），YARN 应用名则由 yarn.application.name 配置控制。
            ClusterClient<ApplicationId> clusterClient = descriptor
                    .deployJobCluster(clusterSpecification, new JobGraph("taier-perjob-placeholder"), true)
                    .getClusterClient();

            // 提交阶段返回的是应用级 id 与内部 jobId，控制台两个都要落库用于后续查询
            String applicationId = clusterClient.getClusterId().toString();
            String flinkJobId = clusterSpecification.getJobGraph().getJobID().toString();

            // 缓存客户端，后续查状态/取消任务可复用，避免重复建连
            clientManager.dealWithDeployCluster(applicationId, clusterClient);
            return Pair.create(flinkJobId, applicationId);
        }
    }

    /**
     * Session模式运行任务
     */
    private Pair<String, String> runJobBySession(JobGraph jobGraph) throws Exception {
        try {
            ClusterClient clusterClient = clientManager.getClusterClient(null);
            JobExecutionResult jobExecutionResult = ClientUtils.submitJob(
                    clusterClient,
                    jobGraph,
                    flinkConfig.getSubmitTimeout(),
                    TimeUnit.MINUTES);
            return Pair.create(jobExecutionResult.getJobID().toString(), null);
        } catch (Exception e) {
            // 提交异常可能意味着 session 已不可用，登记后触发健康探测
            clientManager.dealWithClientError();
            throw new PluginDefineException(e);
        }
    }

    /** 提交结束（无论成败）清理本地任务目录，防止 tmp 目录持续膨胀 */
    @Override
    protected void afterSubmitFunc(JobClient jobClient) {
        try {
            String taskWorkspace = FlinkUtil.getTaskWorkspace(jobClient.getJobId());
            cacheFile.remove(taskWorkspace);
            File localDir = new File(taskWorkspace);
            if (localDir.exists()) {
                FileUtils.deleteDirectory(localDir);
            }
        } catch (Exception e) {
            // 文件删除失败不影响任务执行结束
            LOG.error(jobClient.getJobId() + " clear job dir failed: " + e);
        }
    }

    /** 提交前资源校验：PerJob 校验 Yarn 队列余量，Session 额外校验集群空闲 slot 是否够用 */
    @Override
    public JudgeResult judgeSlots(JobClient jobClient) {

        ClusterMode clusterMode = ClusterMode.getClusteMode(flinkConfig.getClusterMode());

        boolean isPerJob = ClusterMode.isPerjob(clusterMode);
        JudgeResult judgeResult;
        try {
            if (ClusterMode.isStandalone(clusterMode)) {
                // standalone 不走 yarn，只能看现有集群的空闲 slot
                return judgeSessionSlot(jobClient, true);
            }
            // 先判队列级别资源，队列已满时无需再看任务规格
            judgeResult = KerberosUtils.login(flinkConfig, () -> {
                FlinkPerJobResourceInfo perJobResourceInfo = FlinkPerJobResourceInfo.FlinkPerJobResourceInfoBuilder()
                        .withYarnClient(clientManager.getYarnClient())
                        .withQueueName(flinkConfig.getQueue())
                        .withYarnAccepterTaskNumber(flinkConfig.getYarnAccepterTaskNumber())
                        .withProperties(flinkExtProp)
                        .build();

                return perJobResourceInfo.judgeSlots(jobClient);
            }, clientManager.getHadoopConfig().getYarnConfiguration());

            // Session 模式还要校验共享集群的剩余 slot，否则队列有资源但 session 跑不下
            if (judgeResult.available() && !isPerJob) {
                judgeResult = judgeSessionSlot(jobClient, false);
            }
        } catch (Exception e) {
            LOG.error("taskId:{} judgeSlots error: ", jobClient.getJobId(), e);
            judgeResult = JudgeResult.exception("judgeSlots error:" + ExceptionUtil.getErrorMessage(e));
        }
        LOG.info("taskId:{}, judgeResult: {}, reason: {}", jobClient.getJobId(), judgeResult.getResult(), judgeResult.getReason());
        return judgeResult;
    }

    /**
     * judge slot of flink session
     *
     * @param jobClient  job description
     * @param standalone true if flink mode is standalone
     * @return judge result
     */
    public JudgeResult judgeSessionSlot(JobClient jobClient, boolean standalone) {
        try {
            clientManager.getClusterClient(null);
        } catch (Exception e) {
            LOG.warn("taskId: {}, wait flink session client recover: ", jobClient.getJobId(), e);
            return JudgeResult.notOk(ErrorMessageConstant.WAIT_SESSION_RECOVER);
        }
        String slotInfo = null;
        try {
            slotInfo = getMessageByHttp(FlinkUtil.SLOTS_INFO);
        } catch (Exception e) {
            LOG.error("taskId: {}, Connection to jobmanager failed, ", jobClient.getJobId(), e);
            return JudgeResult.notOk("Connection to jobmanager failed");
        }

        // yarn session 的 slot 上限取配置值，standalone 直接以实际空闲数为准故传 0
        FlinkSessionResourceInfo yarnSessionResourceInfo = new FlinkSessionResourceInfo(standalone);
        Integer sessionSlotsLimit = standalone ? 0 :
                Integer.parseInt(flinkExtProp.getProperty(ResourceManagerOptions.MAX_SLOT_NUM.key()));
        yarnSessionResourceInfo.getFlinkSessionSlots(slotInfo, sessionSlotsLimit);
        return yarnSessionResourceInfo.judgeSlots(jobClient);
    }


    /** 沿用父类处理链路，Flink 侧状态获取逻辑统一收敛在 getJobStatus 中 */
    @Override
    protected TaskStatus processJobStatus(JobIdentifier jobIdentifier) {
        return super.processJobStatus(jobIdentifier);
    }

    /**
     * 直接调用rest api直接返回
     */
    @Override
    public TaskStatus getJobStatus(JobIdentifier jobIdentifier) {
        String taskId = jobIdentifier.getJobId();
        String engineJobId = jobIdentifier.getEngineJobId();
        String applicationId = jobIdentifier.getApplicationId();

        if (StringUtils.isEmpty(engineJobId)) {
            LOG.warn("{} getJobStatus is NOTFOUND, because engineJobId is empty.", taskId);
            return TaskStatus.NOTFOUND;
        }

        ClusterClient clusterClient = null;
        try {
            clusterClient = clientManager.getClusterClient(jobIdentifier);
        } catch (Exception e) {
            LOG.error("taskId: {}, get clusterClient error:", taskId, e);
        }

        String jobUrlPath = String.format(ConfigConstant.JOB_URL_FORMAT, engineJobId);
        String response = null;
        Exception urlException = null;
        // 优先走 JobManager REST，取不到再逐级降级，保证任何阶段都能给出状态
        if (clusterClient != null) {
            try {
                String jobUrl = clusterClient.getWebInterfaceURL() + jobUrlPath;
                response = PoolHttpClient.get(jobUrl);
            } catch (Exception e) {
                urlException = e;
            }
        }

        // 作业结束后 JobManager 不再维护该 job，改从 archive 目录读取最后一次快照
        if (StringUtils.isEmpty(response)) {
            try {
                String archiveDir = jobIdentifier.getArchiveFsDir();
                if (StringUtils.isBlank(archiveDir)) {
                    archiveDir = clientManager.getFlinkConfiguration().get(JobManagerOptions.ARCHIVE_DIR);
                }
                response = getMessageFromJobArchive(engineJobId, jobUrlPath, archiveDir);
            } catch (Exception e) {
                if (urlException != null) {
                    LOG.error("taskId: {}, Get job status error from webInterface: ", taskId, urlException);
                }
                LOG.error("taskId: {}, request job status error from jobArchive: ", taskId, e);
            }
        }

        // 最后兜底：PerJob 应用整体状态可从 yarn 侧拿到，能覆盖作业尚未产出 archive 的窗口期
        if (StringUtils.isEmpty(response)) {
            if (StringUtils.isNotEmpty(applicationId)) {
                TaskStatus TaskStatus = getPerJobStatus(applicationId);
                LOG.info("taskId: {}, try getPerJobStatus with yarnClient, status: {}", taskId, TaskStatus.name());
                return TaskStatus;
            }
            return TaskStatus.NOTFOUND;
        }

        try {

            // REST 返回的 state 为小写，统一转大写后映射到 Taier 的任务状态枚举
            Map<String, Object> statusMap = PublicUtil.jsonStrToObject(response, Map.class);
            Object stateObj = statusMap.get("state");
            if (stateObj == null) {
                return TaskStatus.NOTFOUND;
            }

            String state = (String) stateObj;
            state = StringUtils.upperCase(state);
            return TaskStatus.getTaskStatus(state);
        } catch (Exception e) {
            LOG.error("taskId: {}, getJobStatus error: ", taskId, e);
            return TaskStatus.NOTFOUND;
        }
    }

    /**
     * per-job模式其实获取的任务状态是yarn-application状态
     */
    public TaskStatus getPerJobStatus(String applicationId) {
        try {
            return KerberosUtils.login(flinkConfig, () -> {
                ApplicationId appId = ConverterUtils.toApplicationId(applicationId);
                try {
                    ApplicationReport report = clientManager.getYarnClient().getApplicationReport(appId);
                    YarnApplicationState applicationState = report.getYarnApplicationState();
                    switch (applicationState) {
                        case KILLED:
                            return TaskStatus.KILLED;
                        case NEW:
                        case NEW_SAVING:
                            return TaskStatus.CREATED;
                        case SUBMITTED:
                            //FIXME 特殊逻辑,认为已提交到计算引擎的状态为等待资源状态
                            return TaskStatus.WAITCOMPUTE;
                        case ACCEPTED:
                            return TaskStatus.SCHEDULED;
                        case RUNNING:
                            return TaskStatus.RUNNING;
                        case FINISHED:
                            //state 为finished状态下需要兼顾判断finalStatus.
                            FinalApplicationStatus finalApplicationStatus = report.getFinalApplicationStatus();
                            switch (finalApplicationStatus) {
                                case FAILED:
                                case UNDEFINED: {
                                    return TaskStatus.FAILED;
                                }
                                case SUCCEEDED: {
                                    return TaskStatus.FINISHED;
                                }
                                case KILLED: {
                                    return TaskStatus.KILLED;
                                }
                                default: {
                                    return TaskStatus.RUNNING;
                                }
                            }
                        case FAILED:
                            return TaskStatus.FAILED;
                        default:
                            throw new PluginDefineException("Unsupported application state");
                    }
                } catch (YarnException | IOException e) {
                    LOG.error("appId: {}, getPerJobStatus with yarnClient error: ", applicationId, e);
                    return TaskStatus.NOTFOUND;
                }
            }, clientManager.getHadoopConfig().getYarnConfiguration());
        } catch (Exception e) {
            LOG.error("appId: {}, getPerJobStatus with yarnClient error: ", applicationId, e);
            //防止因为kerberos 认证不过出现notfound最后变为failed
            return TaskStatus.RUNNING;
        }
    }

    /** 获取任务异常日志：任务已终止时从 job archive 读取，运行中直接走 JobManager REST */
    @Override
    public String getJobLog(JobIdentifier jobIdentifier) {
        String taskId = jobIdentifier.getJobId();
        String engineJobId = jobIdentifier.getEngineJobId();
        String exceptMessage;
        try {
            if (engineJobId == null) {
                LOG.error("{} getJobLog is null, because engineJobId is empty", taskId);
                return handleJobLog("", "Get jogLog error, because engineJobId is null", "Job has not submitted to yarn, Please waiting moment.");
            }
            String exceptionUrlPath = String.format(ConfigConstant.JOB_EXCEPTIONS_URL_FORMAT, engineJobId);
            TaskStatus jobStatus = getJobStatus(jobIdentifier);
            Boolean isEndStatus = IS_END_STATUS.test(jobStatus);
            Boolean isPerjob = EDeployMode.PERJOB.getType().equals(jobIdentifier.getDeployMode());

            // PerJob 作业结束后应用可能已退出，只有 archive 里还留有异常信息
            if (isPerjob && isEndStatus) {
                String archiveDir = jobIdentifier.getArchiveFsDir();
                if (StringUtils.isBlank(archiveDir)) {
                    archiveDir = clientManager.getFlinkConfiguration().get(JobManagerOptions.ARCHIVE_DIR);
                }
                exceptMessage = getMessageFromJobArchive(engineJobId, exceptionUrlPath, archiveDir);
            } else {
                ClusterClient currClient = clientManager.getClusterClient(jobIdentifier);
                String reqURL = currClient.getWebInterfaceURL();
                exceptMessage = getMessageByHttp(exceptionUrlPath, reqURL);
            }
            String jobLogContent = FlinkUtil.parseEngineLog(exceptMessage);
            LOG.info("taskId: {}, job log content: {}", taskId, StringUtils.substring(jobLogContent, 0, 100));
            return jobLogContent;
        } catch (Exception e) {
            LOG.error("Get job log error, {}", e.getMessage());
            return handleJobLog(engineJobId, ErrorMessageConstant.FLINK_GET_LOG_ERROR_UNDO_RESTART_EXCEPTION, ExceptionUtil.getErrorMessage(e));
        }
    }

    /** 取 JobManager Web 地址，作为拼接 REST 路径的前缀 */
    public String getReqUrl() {
        return clientManager.getClusterClient(null).getWebInterfaceURL();
    }

    /** 以当前集群的 JobManager 地址访问 REST，异常统一转成插件异常抛出 */
    @Override
    public String getMessageByHttp(String path) {
        try {
            String reqUrl = String.format("%s%s", getReqUrl(), path);
            return doKerberosGet(reqUrl);
        } catch (Exception e) {
            throw new PluginDefineException(e);
        }
    }

    /** 指定请求地址的 REST 访问，避免为拿地址重复获取 clusterClient */
    private String getMessageByHttp(String path, String reqURL) {
        try {
            String reqUrl = String.format("%s%s", reqURL, path);
            return doKerberosGet(reqUrl);
        } catch (Exception e) {
            throw new PluginDefineException(e);
        }
    }

    /** 把日志获取失败原因组织成前端可解析的 JSON，保证取日志失败也能给出可读提示 */
    private String handleJobLog(String engineJobId, String exception, String exceptionErr) {
        Map<String, String> map = new LinkedHashMap<>(8);
        map.put("jobId", engineJobId);
        map.put("exception", exception);
        map.put("engineLogErr", exceptionErr);
        return new Gson().toJson(map);
    }

    /**
     * 获取Flink任务执行时的container日志URL及字节大小
     *
     * @return logs
     */
    @Override
    public List<String> getRollingLogBaseInfo(JobIdentifier jobIdentifier) {
        String taskId = jobIdentifier.getJobId();

        List<String> result = Lists.newArrayList();
        try {
            YarnConfiguration yarnConfig = clientManager.getHadoopConfig().getYarnConfiguration();

            String rmWebAddress = HadoopUtils.getRMWebAddress(yarnConfig, clientManager.getYarnClient());
            String amRootURl = String.format(ConfigConstant.YARN_APPLICATION_URL_FORMAT, rmWebAddress, jobIdentifier.getApplicationId());

            String response = ApplicationWSParser.getDataFromYarnRest(flinkConfig, yarnConfig, amRootURl);
            if (!StringUtils.isEmpty(response)) {
                ApplicationWSParser applicationWsParser = new ApplicationWSParser(response);
                String amStatue = applicationWsParser.getParamContent(ApplicationWSParser.AM_STATUE);
                // 仅 RUNNING 状态的应用还持有可访问的日志节点，其余状态直接返回空集合
                if (!StringUtils.equalsIgnoreCase(amStatue, "RUNNING")) {
                    LOG.info("taskId: {}, am statue is {} not running!", taskId, amStatue);
                    return result;
                }

                String amContainerLogsURL = applicationWsParser.getParamContent(ApplicationWSParser.AM_CONTAINER_LOGS_TAG);
                String user = applicationWsParser.getParamContent(ApplicationWSParser.AM_USER_TAG);
                // 取 am 日志地址的主机部分作为模板，所有容器日志都落在同一 NodeManager 上
                String containerLogUrlFormat = UrlUtil.formatUrlHost(amContainerLogsURL);
                String trackingUrl = applicationWsParser.getParamContent(ApplicationWSParser.TRACKING_URL);

                // parse am log
                parseAmLog(applicationWsParser, amContainerLogsURL).ifPresent(result::add);
                // parse containers log
                List<String> containersLogs = parseContainersLog(applicationWsParser, user, containerLogUrlFormat, trackingUrl);
                result.addAll(containersLogs);
            }
        } catch (Exception e) {
            LOG.error("taskId:{}, getRollingLogBaseInfo error: ", taskId, e);
        }
        LOG.info("taskId: {}, getRollingLogBaseInfo: {}", taskId, result);
        return result;
    }

    /**
     * parse am log
     */
    public Optional<String> parseAmLog(ApplicationWSParser applicationWSParser, String amContainerLogsURL) {
        try {
            // 日志页面里的链接是相对路径，需用根地址补全才能直接下载
            String logPreURL = UrlUtil.getHttpRootUrl(amContainerLogsURL);
            LOG.info("jobmanager container logs URL is: {}, logPreURL is {} :", amContainerLogsURL, logPreURL);
            YarnConfiguration yarnConfig = clientManager.getHadoopConfig().getYarnConfiguration();
            ApplicationWSParser.RollingBaseInfo amLogInfo = applicationWSParser.parseContainerLogBaseInfo(flinkConfig, amContainerLogsURL, logPreURL, ConfigConstant.JOBMANAGER_COMPONEN, yarnConfig);
            return Optional.of(JSONObject.toJSONString(amLogInfo));
        } catch (Exception e) {
            LOG.error("parse am Log error! ", e);
        }
        return Optional.empty();
    }

    /** 逐个 TaskManager 容器解析滚动日志的访问地址与字节数，供 worker 拉取日志内容 */
    private List<String> parseContainersLog(ApplicationWSParser applicationWSParser, String user, String containerLogUrlFormat, String trackingUrl) throws IOException {
        List<String> taskManagerInfoStr = Lists.newArrayList();
        try {
            YarnConfiguration yarnConfig = clientManager.getHadoopConfig().getYarnConfiguration();
            List<TaskManagerInfo> taskmanagerInfos = getContainersNameAndHost(trackingUrl);
            // 逐个 TaskManager 解析，单台容器日志取不到不影响其他容器
            for (TaskManagerInfo info : taskmanagerInfos) {
                String[] nameAndHost = parseContainerNameAndHost(info);
                String containerLogUrl = buildContainerLogUrl(containerLogUrlFormat, nameAndHost, user);
                String preUrl = UrlUtil.getHttpRootUrl(containerLogUrl);
                LOG.info("taskManager container logs URL is: {},  preURL is :{}", containerLogUrl, preUrl);
                ApplicationWSParser.RollingBaseInfo rollingBaseInfo = applicationWSParser.parseContainerLogBaseInfo(flinkConfig, containerLogUrl, preUrl, ConfigConstant.TASKMANAGER_COMPONEN, yarnConfig);
                rollingBaseInfo.setOtherInfo(JSONObject.toJSONString(info));
                taskManagerInfoStr.add(JSONObject.toJSONString(rollingBaseInfo));
            }
        } catch (Exception e) {
            LOG.error("parse taskmanager container log error! ", e);
        }

        return taskManagerInfoStr;
    }

    /** 按 Yarn 容器日志 URL 模板拼出可直接访问的地址 */
    private String buildContainerLogUrl(String containerHostPortFormat, String[] nameAndHost, String user) {
        LOG.debug("buildContainerLogUrl name:{},host{},user{} ", nameAndHost[0], nameAndHost[1], user);
        // 先按模板补上主机端口，再拼容器名与用户名，得到 Yarn 容器日志页地址
        String containerUlrPre = String.format(containerHostPortFormat, nameAndHost[1]);
        return String.format(ConfigConstant.YARN_CONTAINER_LOG_URL_FORMAT, containerUlrPre, nameAndHost[0], user);
    }

    /** 从 JobManager REST 拉取 TaskManager 列表，失败时返回空集合以免影响其他日志采集 */
    private List<TaskManagerInfo> getContainersNameAndHost(String trackingUrl) throws IOException {
        List<TaskManagerInfo> containersNameAndHost = Lists.newArrayList();
        try {
            String taskManagerUrl = String.format(ConfigConstant.TASKMANAGERS_URL_FORMAT, trackingUrl);
            String taskManagersInfo = doKerberosGet(taskManagerUrl);
            JSONObject response = JSONObject.parseObject(taskManagersInfo);
            JSONArray taskManagers = response.getJSONArray(ConfigConstant.TASKMANAGERS_KEY);

            containersNameAndHost = IntStream.range(0, taskManagers.size())
                    .mapToObj(taskManagers::getJSONObject)
                    .map(jsonObject -> JSONObject.toJavaObject(jsonObject, TaskManagerInfo.class))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            LOG.error("request task managers error !", e);
        }
        return containersNameAndHost;
    }

    /** 从 akka 地址（akka.tcp://flink@host:port/...）中拆出容器名与主机，用于拼日志地址 */
    private String[] parseContainerNameAndHost(TaskManagerInfo taskmanagerInfo) {
        String containerName = taskmanagerInfo.getId();
        String akkaPath = taskmanagerInfo.getPath();
        String host = "";
        try {
            LOG.info("parse akkaPath: {}", akkaPath);
            host = akkaPath.split("[@:]")[2];
        } catch (Exception e) {
            LOG.error("parseContainersHost error ", e);
        }
        return new String[]{containerName, host};
    }

    /** 获取 checkpoint 信息，已终止任务同样回退到 job archive 读取，避免 REST 不可用导致丢失 */
    @Override
    public String getCheckpoints(JobIdentifier jobIdentifier) {

        String taskId = jobIdentifier.getJobId();
        String engineJobId = jobIdentifier.getEngineJobId();
        String checkpointMsg = "";
        if (StringUtils.isEmpty(engineJobId)) {
            LOG.warn("{} getCheckpoints is null, because engineJobId is empty", jobIdentifier.getJobId());
            return checkpointMsg;
        }

        TaskStatus taskStatus = TaskStatus.NOTFOUND;
        try {
            String checkpointUrlPath = String.format(ConfigConstant.JOB_CHECKPOINTS_URL_FORMAT, engineJobId);
            taskStatus = getJobStatus(jobIdentifier);
            Boolean isEndStatus = IS_END_STATUS.test(taskStatus);
            Boolean isPerJob = EDeployMode.PERJOB.getType().equals(jobIdentifier.getDeployMode());
            // PerJob 结束后应用已释放，只能从 archive 里取 checkpoint；运行中直接查 REST
            if (isPerJob && isEndStatus) {
                // 优先用任务自身记录的 archive 目录，兼容提交后配置被改动的情况
                String archiveDir = jobIdentifier.getArchiveFsDir();
                if (StringUtils.isBlank(archiveDir)) {
                    archiveDir = clientManager.getFlinkConfiguration().get(JobManagerOptions.ARCHIVE_DIR);
                }
                checkpointMsg = getMessageFromJobArchive(engineJobId, checkpointUrlPath, archiveDir);
            } else {
                ClusterClient currClient = clientManager.getClusterClient(jobIdentifier);
                String reqURL = currClient.getWebInterfaceURL();
                checkpointMsg = getMessageByHttp(checkpointUrlPath, reqURL);
            }
        } catch (Exception e) {
            LOG.error("taskId: {}, taskStatus is {}, Get checkpoint error: ", taskId, taskStatus.name(), e);
        }
        // todo: 为什么截取200个字符
        LOG.info("taskId: {}, getCheckpoints: {}", taskId, StringUtils.substring(checkpointMsg, 0, 200));
        return checkpointMsg;
    }

    /** 取消任务：Session/Standalone 直接 cancel，PerJob 优先带 savepoint 取消，强制取消则直接杀 application */
    @Override
    public JobResult cancelJob(JobIdentifier jobIdentifier) {
        try {
            return KerberosUtils.login(flinkConfig, () -> {
                String taskId = jobIdentifier.getJobId();
                String engineJobId = jobIdentifier.getEngineJobId();
                String appId = jobIdentifier.getApplicationId();
                TaskStatus TaskStatus = null;
                try {
                    TaskStatus = getJobStatus(jobIdentifier);

                    // 已处于终态的任务无需再取消，直接返回成功，保证重复取消幂等
                    if (TaskStatus != null && !TaskStatus.getStoppedStatus().contains(TaskStatus.getStatus())) {
                        ClusterClient targetClusterClient = clientManager.getClusterClient(jobIdentifier);
                        // engineJobId 是 32 位十六进制字符串，需转字节数组才能构造 JobID
                        JobID jobId = new JobID(org.apache.flink.util.StringUtils.hexStringToByte(jobIdentifier.getEngineJobId()));

                        EDeployMode deployMode = EDeployMode.getByType(jobIdentifier.getDeployMode());
                        switch (deployMode) {
                            case SESSION:
                            case STANDALONE: {
                                // session job cancel
                                Object ack = targetClusterClient.cancel(jobId).get(jobIdentifier.getTimeout(), TimeUnit.MILLISECONDS);
                                LOG.info("taskId: {}, job[{}] cancel success with ack : {}", taskId, engineJobId, ack.toString());
                                break;
                            }
                            case PERJOB: {
                                // perJob cancel：强制取消直接杀应用；否则先尽力保存点，失败逐级降级
                                if (jobIdentifier.isForceCancel()) {
                                    return killApplication(jobIdentifier);
                                }
                                if (!cancelWithSavepointQuietly(targetClusterClient, jobId, jobIdentifier)
                                        && !cancelJobQuietly(targetClusterClient, jobId, jobIdentifier)) {
                                    return killApplication(jobIdentifier);
                                }
                                break;
                            }
                            default: {
                                LOG.warn("taskId: {}, job[{}] cancel failed Unexpected deployMode type: {}", taskId, engineJobId, deployMode);
                            }
                        }
                    }
                    return JobResult.createSuccessResult(jobIdentifier.getEngineJobId());
                } catch (Exception e) {
                    if (TaskStatus != null) {
                        LOG.warn("taskId: {}, cancel job error jobStatus is: {}", taskId, TaskStatus.name());
                    }

                    LOG.error("taskId: {} engineJobId:{} applicationId:{} cancelJob error.", taskId, engineJobId, appId, e);
                    return JobResult.createErrorResult(e);
                }
            }, clientManager.getHadoopConfig().getYarnConfiguration());
        } catch (Exception exception) {
            LOG.error("taskId: {} engineJobId: {} applicationId: {} cancelJob error: ", jobIdentifier.getJobId(), jobIdentifier.getEngineJobId(), jobIdentifier.getApplicationId(), exception);
            return JobResult.createErrorResult(exception);
        }
    }

    /**
     * 带 savepoint 取消。
     *
     * <p>未开启 checkpoint 的作业无法生成 savepoint，存储不可写或超时同样会失败，
     * 这些情况返回 false，由调用方降级为普通取消。</p>
     */
    private boolean cancelWithSavepointQuietly(ClusterClient clusterClient, JobID jobId, JobIdentifier jobIdentifier) {
        try {
            Object savepointPath = clusterClient.cancelWithSavepoint(jobId, null, SavepointFormatType.CANONICAL)
                    .get(jobIdentifier.getTimeout(), TimeUnit.MILLISECONDS);
            LOG.info("taskId: {}, job[{}] cancelWithSavepoint success, savepoint path {}",
                    jobIdentifier.getJobId(), jobId.toHexString(), savepointPath);
            return true;
        } catch (Exception e) {
            LOG.warn("taskId: {}, job[{}] cancelWithSavepoint failed, fallback to plain cancel. cause: {}",
                    jobIdentifier.getJobId(), jobId.toHexString(), rootCauseMessage(e));
            return false;
        }
    }

    /** 普通取消，不产生 savepoint；失败返回 false 由调用方从 yarn 侧兜底 */
    private boolean cancelJobQuietly(ClusterClient clusterClient, JobID jobId, JobIdentifier jobIdentifier) {
        try {
            Object ack = clusterClient.cancel(jobId).get(jobIdentifier.getTimeout(), TimeUnit.MILLISECONDS);
            LOG.info("taskId: {}, job[{}] plain cancel success with ack: {}",
                    jobIdentifier.getJobId(), jobId.toHexString(), ack);
            return true;
        } catch (Exception e) {
            LOG.warn("taskId: {}, job[{}] plain cancel failed, fallback to kill yarn application. cause: {}",
                    jobIdentifier.getJobId(), jobId.toHexString(), rootCauseMessage(e));
            return false;
        }
    }

    /** 取最内层异常描述，避免日志里只剩 CompletionException 外壳 */
    private static String rootCauseMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.toString();
    }

    /**
     * force kill yarn application
     */
    private JobResult killApplication(JobIdentifier jobIdentifier) {
        try {
            ApplicationId applicationId = ConverterUtils.toApplicationId(jobIdentifier.getApplicationId());
            clientManager.getYarnClient().killApplication(applicationId);
            LOG.info("jobId:{} engineJobId:{} applicationId:{} yarnClient kill application success.", jobIdentifier.getJobId(), jobIdentifier.getEngineJobId(), jobIdentifier.getApplicationId());
            return JobResult.createSuccessResult(jobIdentifier.getEngineJobId());
        } catch (Exception killException) {
            LOG.error("jobId:{} engineJobId:{} applicationId:{} yarnClient kill application error:", jobIdentifier.getJobId(), jobIdentifier.getEngineJobId(), jobIdentifier.getApplicationId(), killException);
            return JobResult.createErrorResult(killException);
        }
    }


    /**
     * find out jobManager location
     * example：
     * http://kudu1:8088/
     */
    @Override
    public String getJobMaster(JobIdentifier jobIdentifier) {
        try {
            return KerberosUtils.login(flinkConfig, () -> {
                ApplicationId applicationId = (ApplicationId) clientManager.getClusterClient(jobIdentifier).getClusterId();

                String url = null;
                try {
                    url = clientManager.getYarnClient().getApplicationReport(applicationId).getTrackingUrl();
                    url = StringUtils.substringBefore(url.split("//")[1], "/");
                } catch (Exception e) {
                    LOG.error(jobIdentifier.getJobId() + " Getting URL failed" + e);
                }
                return url;
            }, clientManager.getHadoopConfig().getYarnConfiguration());
        } catch (Exception e) {
            LOG.error("", e);
            return null;
        }
    }


    /** shipfile 模式下插件已随作业上传、由集群端加载，清空客户端 classpath 避免重复加载与类冲突 */
    private void clearClassPathShipFileLoadMode(PackagedProgram packagedProgram) {
        if (ConfigConstant.FLINK_PLUGIN_SHIPFILE_LOAD.equalsIgnoreCase(flinkConfig.getPluginLoadMode())) {
            packagedProgram.getClasspaths().clear();
        }
    }

    /**
     * download log file from hdfs, which placed in dir of jobmanager.archive.fs.dir
     * example:
     * {
     * "archive":[
     * {
     * "path":"",
     * "json":""
     * },{
     * "path":"",
     * "json":""
     * }
     * ]
     * }
     */
    public String getMessageFromJobArchive(String jobId, String urlPath, String archiveDir) throws Exception {
        String jobArchivePath = archiveDir + ConfigConstant.SP + jobId;

        return KerberosUtils.login(flinkConfig, () -> {
            JsonParser jsonParser = new JsonParser();
            try (
                    InputStream is = FileUtil.readStreamFromFile(jobArchivePath,
                            clientManager.getHadoopConfig().getCoreConfiguration());
                    InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                JsonObject jobArchiveAll = (JsonObject) jsonParser.parse(reader);
                Preconditions.checkNotNull(jobArchiveAll, jobId + "jobArchive is null");
                // todo: json解析映射应该更规范化
                // archive 是一组 {path, json}，用 REST 路径做 key 取回原始响应体
                JsonArray jsonArray = jobArchiveAll.getAsJsonArray("archive");
                for (JsonElement ele : jsonArray) {
                    JsonObject obj = ele.getAsJsonObject();
                    if (StringUtils.equals(obj.get("path").getAsString(), urlPath)) {
                        String exception = obj.get("json").getAsString();
                        if (StringUtils.isNotBlank(exception)) {
                            return exception;
                        }
                    }
                }
                throw new PluginDefineException(String.format("Not found Message from jobArchive, jobId[%s], urlPath[%s]", jobId, urlPath));
            } catch (Exception e) {
                throw new PluginDefineException(e);
            }
        }, clientManager.getHadoopConfig().getCoreConfiguration());
    }


    /** 带 Kerberos 认证的 GET 请求，Yarn REST 与 Flink REST 共用同一套 HTTP 配置 */
    private String doKerberosGet(String url) throws Exception {
        return KerberosUtils.login(
                flinkConfig, () -> {
                    String response = "";
                    try {
                        response = HttpClientUtil
                                .builder()
                                .setBaseConfig(flinkConfig)
                                .build()
                                .get(url);
                    } catch (Exception e) {
                        throw new PluginDefineException(e);
                    }
                    return response;
                }, clientManager.getHadoopConfig().getYarnConfiguration());
    }


    /** 语法校验：完整走一遍 JobGraph 构建但不提交，校验结束后复用 afterSubmitFunc 清理工作目录 */
    @Override
    public CheckResult grammarCheck(JobClient jobClient) {

        CheckResult checkResult = CheckResult.success();
        String taskId = jobClient.getJobId();
        try {
            // 1. before download jar
            beforeSubmitFunc(jobClient);

            // 2. flink sql args
            String taskWorkspace = FlinkUtil.getTaskWorkspace(jobClient.getJobId());
            List<String> args = pluginConfig.buildProgramArgs(jobClient);
            List<String> attachJarLists = cacheFile.get(taskWorkspace);


            List<URL> attachJarUrls = Lists.newArrayList();
            if (!CollectionUtils.isEmpty(attachJarLists)) {
                args.add("-addjar");
                String attachJarStr = PublicUtil.objToString(attachJarLists);
                args.add(URLEncoder.encode(attachJarStr, Charsets.UTF_8.name()));

                attachJarUrls = attachJarLists.stream().map(k -> {
                    try {
                        return new File(k).toURL();
                    } catch (MalformedURLException e) {
                        throw new PluginDefineException(e);
                    }
                }).collect(Collectors.toList());
            }

            JarFileInfo coreJarInfo = pluginConfig.getCoreJarInfo();
            jobClient.setCoreJarInfo(coreJarInfo);


            // 3. build jobGraph
            String[] programArgs = args.toArray(new String[args.size()]);
            // 复用提交时的配置，确保校验与真实提交的环境一致，避免“校验通过但提交失败”
            Configuration flinkConfig = clientManager.getFlinkConfiguration();
            String dtstackAppend = ConfigConstant.PARENT_FIRST_LOADER_PATTERNS_DEFAULT;
            flinkConfig.set(CoreOptions.ALWAYS_PARENT_FIRST_LOADER_PATTERNS_ADDITIONAL,
                    FlinkUtil.toParentFirstLoaderPatterns(dtstackAppend));
            PackagedProgram program = PackagedProgram.newBuilder()
                    .setJarFile(new File(coreJarInfo.getJarPath()))
                    .setUserClassPaths(attachJarUrls)
                    .setConfiguration(flinkConfig)
                    .setArguments(programArgs)
                    .build();
            // 能构建出 JobGraph 即说明 SQL 可解析，不真正提交
            PackagedProgramUtils.createJobGraph(program, flinkConfig, 1, false);

            LOG.info("TaskId: {}, GrammarCheck success!", taskId);
        } catch (Exception e) {
            LOG.error("TaskId: {}, GrammarCheck error: ", taskId, e);
            checkResult = CheckResult.exception(ExceptionUtil.getErrorMessage(e));
        } finally {
            try {
                afterSubmitFunc(jobClient);
            } catch (Exception e) {
                LOG.error(jobClient.getJobId() + "failed to deal with aftermath.", e);
            }
        }
        return checkResult;
    }
}
