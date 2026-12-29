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


package com.dtstack.taier.flink.session.client;

import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.flink.client.AbstractClientManager;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.config.HadoopConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.flink.constant.ErrorMessageConstant;
import com.dtstack.taier.flink.session.check.SessionHealthInfo;
import com.dtstack.taier.flink.session.check.SessionStatusMonitor;
import com.dtstack.taier.flink.util.FileUtil;
import com.dtstack.taier.flink.util.FlinkUtil;
import com.dtstack.taier.pluginapi.CustomThreadFactory;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.pluginapi.leader.LeaderNode;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.flink.client.deployment.ClusterSpecification;
import org.apache.flink.client.program.ClusterClient;
import org.apache.flink.client.program.ClusterClientProvider;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.HighAvailabilityOptions;
import org.apache.flink.configuration.SecurityOptions;
import org.apache.flink.runtime.jobmanager.HighAvailabilityMode;
import org.apache.flink.util.FlinkException;
import org.apache.flink.yarn.YarnClusterDescriptor;
import org.apache.flink.yarn.configuration.YarnConfigOptions;
import org.apache.hadoop.yarn.api.records.ApplicationId;
import org.apache.hadoop.yarn.api.records.ApplicationReport;
import org.apache.hadoop.yarn.api.records.YarnApplicationState;
import org.apache.hadoop.yarn.client.api.YarnClient;
import org.apache.hadoop.yarn.conf.YarnConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Session 模式的客户端管理：多 worker 通过分布式锁选主，由 leader 负责拉起/重建
 * yarn session，并周期性做健康探测，其余节点只复用该 session
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class SessionClientManager extends AbstractClientManager {

    private static final Logger LOG = LoggerFactory.getLogger(SessionClientManager.class);

    /** 版本标识参与 session 应用名，避免多版本引擎共用同一 session */
    private static final String FLINK_VERSION = "flink116";
    /**
     * session 应用名后缀（集群_队列_版本），仅作作用域区分，不保证唯一。
     * 与 sessionName 前缀、队列和运行态共同筛选 YARN 应用；同配置 worker 用它生成同一选主锁路径。
     */
    private final String sessionAppNameSuffix;
    private final LeaderNode leaderNode = LeaderNode.getInstance();
    /** 选主锁路径，保证同一 session 只有 leader 负责拉起 */
    private final String lockPath;

    /** session 启动规格，standalone 不涉及，仅在拉起 yarn session 时使用 */
    private ClusterSpecification yarnSessionSpecification;

    /** 当前 session 的 applicationId */
    private volatile ApplicationId clusterId;
    /** 当前 session 的客户端，健康检查与任务提交共用 */
    private volatile ClusterClient<ApplicationId> clusterClient;
    /** 当前 worker 是否为 leader */
    private final AtomicBoolean isLeader = new AtomicBoolean(false);
    /** session 健康状态与提交失败计数 */
    private final SessionHealthInfo sessionHealthInfo = new SessionHealthInfo();
    /** 保证监控线程只启动一次 */
    private final AtomicBoolean startMonitor = new AtomicBoolean(false);
    /** 锁服务未就绪只提示一次，避免每轮选主刷日志 */
    private final AtomicBoolean lockServiceMissingWarned = new AtomicBoolean(false);
    /** 锁服务异常只提示一次，拿到锁后重置 */
    private final AtomicBoolean lockServiceErrorWarned = new AtomicBoolean(false);
    /** session 状态监控线程池，单线程常驻 */
    private ExecutorService yarnMonitorService;

    public SessionClientManager(FlinkConfig flinkConfig, HadoopConfig hadoopConf, Configuration flinkGlobalConfiguration) {
        super(flinkConfig, hadoopConf);
        // add session name
        this.sessionAppNameSuffix = String.format("%s_%s_%s",
                flinkConfig.getCluster(),
                flinkConfig.getQueue(),
                FLINK_VERSION);
        flinkConfiguration.setString(YarnConfigOptions.APPLICATION_NAME,
                flinkConfig.getFlinkSessionName() + ConfigConstant.SPLIT + sessionAppNameSuffix);
        addFlinkConfiguration(flinkGlobalConfiguration);
        // 不支持的 resolve-order 会让 AM 启动即失败，部署前拦截
        FlinkUtil.validateClassLoaderResolveOrder(flinkConfiguration);
        this.yarnSessionSpecification = FlinkUtil.createClusterSpecification(flinkConfiguration, 0, null, null);

        this.lockPath = String.format("%s/%s",
                this.sessionAppNameSuffix,
                flinkConfig.getFlinkSessionName().replace("\\s",""));

        // 缺探测 jar 会导致自愈失效，在拉起 session 前失败
        validateSessionCheckJar();

        start();
    }

    /** 开启探测（checkSubmitJobGraphInterval > 0）时校验探测 jar 存在，缺失直接失败 */
    private void validateSessionCheckJar() {
        int interval = flinkConfig.getCheckSubmitJobGraphInterval();
        if (interval <= 0) {
            LOG.warn("Session health probe is disabled (checkSubmitJobGraphInterval={}), session self-healing is off.", interval);
            return;
        }

        String jarPath = SessionStatusMonitor.resolveSessionCheckJarPath(flinkConfig);
        if (!new File(jarPath).isFile()) {
            throw new PluginDefineException(String.format(
                    "Session check jar not found: %s. Health probe is enabled (checkSubmitJobGraphInterval=%d) but the jar "
                            + "is missing, so the session can not be verified or self-healed. "
                            + "Build taier-worker-plugin.flink.common (dt-flink-check.jar), set sessionCheckJarPath, "
                            + "or disable probing with checkSubmitJobGraphInterval=0.",
                    jarPath, interval));
        }
    }

    public SessionHealthInfo getSessionHealthInfo() {
        return sessionHealthInfo;
    }

    public String getSessionAppNameSuffix() {
        return sessionAppNameSuffix;
    }

    public ApplicationId getClusterId() {
        return clusterId;
    }

    public AtomicBoolean getIsLeader() {
        return isLeader;
    }

    /**
     * check if session start, if not, build a new session
     */
    public void start(){
        try {
            // flush role at current worker node.
            flushRole();
            LOG.info("Initializing Flink YARN session: appName={}, queue={}, clusterSuffix={}, leader={}, autoStart={}, lockPath={}, flinkLibDir={}, highAvailability={}",
                    flinkConfiguration.getString(YarnConfigOptions.APPLICATION_NAME), flinkConfig.getQueue(), sessionAppNameSuffix,
                    isLeader.get(), flinkConfig.getSessionStartAuto(), lockPath, flinkConfig.getFlinkLibDir(), flinkConfig.getFlinkHighAvailability());
            KerberosUtils.login(flinkConfig,
                    this::startAndGetSessionClusterClient,
                    hadoopConfig.getYarnConfiguration());
        } catch (Exception e) {
            throw new PluginDefineException("init SessionClient startAndGetSessionClusterClient error.", e);
        } finally {
            releaseLock();
        }
    }

    /** 与父类一致，单独覆盖以便 session 侧扩展配置合并时机 */
    @Override
    public void addFlinkConfiguration(Configuration flinkGlobalConfiguration) {
        this.flinkConfiguration.addAll(flinkGlobalConfiguration);
    }

    /** 启动常驻监控线程，负责 session 存活检测与自动重建；仅启动一次 */
    private void startYarnSessionClientMonitor() {

        String threadName = String.format("%s-%s",sessionAppNameSuffix, "flink_yarn_monitor");
        LOG.warn("Start a yarn session client monitor [{}].", threadName);
        yarnMonitorService = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), new CustomThreadFactory(threadName));

        //启动守护线程---用于获取当前application状态和更新flink对应的application
        yarnMonitorService.submit(new SessionStatusMonitor(this));
    }

    /** 刷新 session 健康状态，并确保监控线程已启动；供启动流程与 rebuild 流程复用 */
    public ClusterClient<ApplicationId> startAndGetSessionClusterClient() {
        boolean startRs = startFlinkYarnSession();
        LOG.info("Flink YARN session initialization result: success={}, applicationId={}, leader={}, autoStart={}",
                startRs, clusterId, isLeader.get(), flinkConfig.getSessionStartAuto());
        if (startRs) {
            sessionHealthInfo.healthy();
        } else {
            sessionHealthInfo.unHealthy();
        }
        if (startMonitor.compareAndSet(false, true)) {
            startYarnSessionClientMonitor();
        }
        return clusterClient;
    }

    /** 先尝试接管已有 session，不存在时仅 leader 且开启自动启动才真正部署，防止各节点重复拉起 */
    private boolean startFlinkYarnSession() {
        try {
            ClusterClient<ApplicationId> retrieveClusterClient = null;
            // 先尝试接管已有 session：多 worker 部署时后启动的节点直接复用，无需再部署
            try {
                retrieveClusterClient = initYarnClusterClient();
            } catch (Exception e) {
                LOG.warn("Failed to retrieve existing Flink YARN session: appNamePrefix={}, queue={}, appNameSuffix={}",
                        flinkConfig.getFlinkSessionName(), flinkConfig.getQueue(), sessionAppNameSuffix, e);
            }

            if (retrieveClusterClient != null) {
                clusterClient = retrieveClusterClient;
                clusterId = clusterClient.getClusterId();
                LOG.info("retrieve flink client with yarn session success");
                return true;
            }

            LOG.info("Current role is [{}] and session start auto is {} and Lock path is {}", isLeader.get() ? "Leader" : "Follower", flinkConfig.getSessionStartAuto(), lockPath);
            // 只有 leader 且允许自动拉起时才部署，避免所有 worker 同时起多套 session
            if(isLeader.get() && flinkConfig.getSessionStartAuto()){
                LOG.info("Deploying new Flink YARN session: appName={}, queue={}, specification={}",
                        flinkConfiguration.getString(YarnConfigOptions.APPLICATION_NAME), flinkConfig.getQueue(), yarnSessionSpecification);
                try {
                    try (
                            YarnClusterDescriptor yarnSessionDescriptor = createYarnSessionClusterDescriptor();
                    ) {
                        clusterClient = yarnSessionDescriptor.deploySessionCluster(yarnSessionSpecification).getClusterClient();
                        clusterId = clusterClient.getClusterId();
                    }
                    return true;
                } catch (FlinkException e) {
                    LOG.error("Couldn't deploy Yarn session cluster, ", e);
                    throw e;
                }
            }
        } catch (Exception e) {
            // 这个方法不抛出异常，只有返回值
            LOG.error("Couldn't deploy Yarn session cluster:", e);
        }
        return false;
    }

    /**
     * get cluster client by session status montior
     * need'nt judge session state.
     * because it's watch session state. when session is unhealthy, it will restart session by this cluster client.
     * @return
     */
    public ClusterClient<ApplicationId> getClusterClient() {
        return clusterClient;
    }

    /**
     * get cluster client by flink client.
     * should judge session state is healthy.
     * because this method provides external services.
     * @param jobIdentifier
     * @return
     */
    @Override
    public ClusterClient<ApplicationId> getClusterClient(JobIdentifier jobIdentifier) {
        if (!sessionHealthInfo.getSessionState()) {
            LOG.warn(ErrorMessageConstant.WAIT_SESSION_RECOVER);
            // TODO 抛出一个FlinkSessionUnhealthyException类型？
            throw new PluginDefineException(ErrorMessageConstant.WAIT_SESSION_RECOVER);
        }
        return clusterClient;
    }

    /** 提交失败累加计数，让健康检查不必等到轮询周期即可触发探测 */
    @Override
    public void dealWithClientError() {
        sessionHealthInfo.incrSubmitError();
    }

    /** 在 yarn 上检索本集群的 session 应用并接管，找不到直接抛错由上层决定是否重建 */
    public ClusterClient<ApplicationId> initYarnClusterClient() {
        // 用副本而不是共享配置，因为 retrieve 过程中需要写入 clusterId 等应用级参数
        Configuration newConf = new Configuration(flinkConfiguration);
        ApplicationId applicationId = acquireAppIdAndSetClusterId(newConf);
        if (applicationId == null) {
            throw new PluginDefineException("No flink session found on yarn cluster.");
        }

        // 未开启 HA 时清掉 zookeeper 相关项，否则客户端会尝试连接不存在的 ZK
        if (!flinkConfig.getFlinkHighAvailability()) {
            setNoneHaModeConfig(newConf);
        }

        YarnClusterDescriptor clusterDescriptor = getClusterDescriptor(newConf, hadoopConfig.getYarnConfiguration());

        ClusterClient<ApplicationId> clusterClient;
        try {
            ClusterClientProvider<ApplicationId> clusterClientProvider = clusterDescriptor.retrieve(applicationId);
            clusterClient = clusterClientProvider.getClusterClient();
        } catch (Exception e) {
            throw new PluginDefineException("No flink session, Couldn't retrieve Yarn cluster.");
        }

        LOG.warn("---init flink client with yarn session success----");

        return clusterClient;
    }

    /** 在运行中的应用中按“队列 + 前缀名 + 后缀名”筛选 session，同名多实例时取资源最大的一个 */
    public ApplicationId acquireAppIdAndSetClusterId(Configuration configuration) {
        try {
            Set<String> set = new HashSet<>();
            set.add("Apache Flink");
            EnumSet<YarnApplicationState> enumSet = EnumSet.noneOf(YarnApplicationState.class);
            enumSet.add(YarnApplicationState.RUNNING);
            enumSet.add(YarnApplicationState.ACCEPTED);

            YarnClient yarnClient = getYarnClient();
            if (null == yarnClient) {
                throw new PluginDefineException("getYarnClient error, Yarn Client is null!");
            }

            List<ApplicationReport> reportList = yarnClient.getApplications(set, enumSet);

            int maxMemory = -1;
            int maxCores = -1;
            ApplicationId applicationId = null;

            for (ApplicationReport report : reportList) {
                LOG.info("filter flink session application current reportName:{} queue:{} status:{}",
                        report.getName(), report.getQueue(), report.getYarnApplicationState());
                // 四个条件必须同时满足：运行中、队列匹配、session 名前缀匹配、集群后缀匹配
                boolean checkState = report.getYarnApplicationState().equals(YarnApplicationState.RUNNING);
                boolean checkQueue = report.getQueue().endsWith(flinkConfig.getQueue());
                boolean checkPrefixName = report.getName().startsWith(flinkConfig.getFlinkSessionName());
                boolean checkSuffixName = report.getName().endsWith(sessionAppNameSuffix);
                if(!checkState || !checkQueue || !checkPrefixName || !checkSuffixName){
                    continue;
                }

                int thisMemory = report.getApplicationResourceUsageReport().getNeededResources().getMemory();
                int thisCores = report.getApplicationResourceUsageReport().getNeededResources().getVirtualCores();
                LOG.info("current flink session memory {},Cores{}", thisMemory, thisCores);
                // 存在多套同名 session（如人工起的残留）时，选申请资源最多的一套，通常是实际在服务的那套
                if (thisMemory > maxMemory
                        || (thisMemory == maxMemory && thisCores > maxCores)) {
                    maxMemory = thisMemory;
                    maxCores = thisCores;
                    applicationId = report.getApplicationId();
                    //flinkClusterId不为空 且 yarn session不是由engine来管控时，需要设置clusterId（兼容手动启动yarn session的情况）
                    if (StringUtils.isBlank(configuration.getValue(HighAvailabilityOptions.HA_CLUSTER_ID))
                            || report.getName().endsWith(sessionAppNameSuffix)) {
                        configuration.setString(HighAvailabilityOptions.HA_CLUSTER_ID, applicationId.toString());
                    }
                }

            }
            return applicationId;
        } catch (Exception e) {
            throw new PluginDefineException(e);
        }
    }

    /** 组装 session 启动描述符：HA/keytab 配置、插件包 shipfile、flink lib classpath 一并准备 */
    public YarnClusterDescriptor createYarnSessionClusterDescriptor() throws MalformedURLException {
        Configuration newConf = new Configuration(flinkConfiguration);

        String flinkJarPath = flinkConfig.getFlinkLibDir();
        String pluginLoadMode = flinkConfig.getPluginLoadMode();
        YarnConfiguration yarnConf = hadoopConfig.getYarnConfiguration();

        FileUtil.checkFileExist(flinkJarPath);

        if (!flinkConfig.getFlinkHighAvailability()) {
            setNoneHaModeConfig(newConf);
        } else {
            //由engine管控的yarnsession clusterId不进行设置，默认使用appId作为clusterId
            // 手动配置的 clusterId 会让新 session 抢用旧 session 的 ZK 元数据
            newConf.removeConfig(HighAvailabilityOptions.HA_CLUSTER_ID);
        }

        List<File> keytabFiles = null;
        // 开启 kerberos 时先把 keytab/krb5 写入配置并拿到需要上传的文件
        if (flinkConfig.isOpenKerberos()) {
            keytabFiles = getKeytabFilesAndSetSecurityConfig(newConf);
        }

        newConf = setHdfsFlinkJarPath(flinkConfig, newConf);

        YarnClusterDescriptor clusterDescriptor = getClusterDescriptor(newConf, yarnConf);

        // shipfile 模式下插件必须随 session 一起上传，否则运行期找不到连接器
        if (StringUtils.isNotBlank(pluginLoadMode) && ConfigConstant.FLINK_PLUGIN_SHIPFILE_LOAD.equalsIgnoreCase(pluginLoadMode)) {
            newConf.setString(ConfigConstant.FLINKX_PLUGIN_LOAD_MODE, flinkConfig.getPluginLoadMode());

            String flinkPluginRoot = flinkConfig.getChunjunDistDir();
            if (StringUtils.isNotBlank(flinkPluginRoot)) {
                String syncPluginDir = flinkPluginRoot;
                File syncFile = new File(syncPluginDir);
                if (!syncFile.exists()) {
                    throw new PluginDefineException("syncPlugin path is null");
                }
                // 排除 zip 包，只上传解压后的插件目录内容
                List<File> pluginPaths = Arrays.stream(syncFile.listFiles())
                        .filter(file -> !file.getName().endsWith("zip"))
                        .collect(Collectors.toList());
                clusterDescriptor.addShipFiles(pluginPaths);
            }
        }
        if(CollectionUtils.isNotEmpty(keytabFiles)){
            clusterDescriptor.addShipFiles(keytabFiles);
        }
        List<URL> classpaths = getFlinkJarFile(flinkJarPath, clusterDescriptor);
        clusterDescriptor.setProvidedUserJarFiles(classpaths);

        return clusterDescriptor;
    }

    /**
     * set the copy of configuration
     */
    public void setNoneHaModeConfig(Configuration configuration) {
        configuration.setString(HighAvailabilityOptions.HA_MODE, HighAvailabilityMode.NONE.toString());
        configuration.removeConfig(HighAvailabilityOptions.HA_CLUSTER_ID);
        configuration.removeConfig(HighAvailabilityOptions.HA_ZOOKEEPER_ROOT);
        configuration.removeConfig(HighAvailabilityOptions.HA_ZOOKEEPER_QUORUM);
    }

    /** 从集群 keytab 目录挑出任务提交用的 keytab 与 krb5.conf，并写入安全配置、返回需上传的文件 */
    private List<File> getKeytabFilesAndSetSecurityConfig(Configuration config) {
        Map<String, File> keytabs = new HashMap<>();
        String remoteDir = flinkConfig.getRemoteDir();

        // 任务提交keytab
        String clusterKeytabDirPath = com.dtstack.taier.pluginapi.constrant.ConfigConstant.LOCAL_KEYTAB_DIR_PARENT + remoteDir;
        File clusterKeytabDir = new File(clusterKeytabDirPath);
        File[] clusterKeytabFiles = clusterKeytabDir.listFiles();

        if (clusterKeytabFiles == null || clusterKeytabFiles.length == 0) {
            throw new PluginDefineException("not find keytab file from " + clusterKeytabDirPath);
        }
        for (File file : clusterKeytabFiles) {
            String fileName = file.getName();
            String keytabPath = file.getAbsolutePath();
            String keytabFileName = flinkConfig.getPrincipalFile();

            if (StringUtils.equals(fileName, keytabFileName)) {
                String principal = flinkConfig.getPrincipal();
                if (StringUtils.isEmpty(principal)) {
                    principal = KerberosUtils.getPrincipal(keytabPath);
                }
                config.setString(SecurityOptions.KERBEROS_LOGIN_KEYTAB, keytabPath);
                config.setString(SecurityOptions.KERBEROS_LOGIN_PRINCIPAL, principal);
                continue;
            }
            if (StringUtils.endsWith(fileName, ".conf") || StringUtils.endsWith(fileName, ".keytab")) {
                keytabs.put(file.getName(), file);
            }
        }

        return new ArrayList<>(keytabs.values());
    }

    /**
     * flush current node role.
     */
    public void flushRole(){
        boolean previousLeader = isLeader.get();
        boolean isLock = tryLock(lockPath);
        if (LOG.isDebugEnabled()) {
            LOG.debug("LockPath {}, lock result {} ", lockPath, isLock);
        }
        isLeader.set(isLock);
        // 仅在角色切换时记录，便于确认故障后是否有节点接管
        if (previousLeader != isLock) {
            LOG.info("Session leader role changed: {} -> {}, lockPath={}",
                    previousLeader ? "Leader" : "Follower", isLock ? "Leader" : "Follower", lockPath);
        }
    }

    /**
     * get distribute lock
     *
     * <p>区分三种结果：锁服务未就绪（部署问题，提示一次并恒为 Follower）、
     * 锁被其他 worker 持有（正常竞争，debug）、锁服务异常（打错误栈但只提示一次）。</p>
     */
    private boolean tryLock(String lockPath) {
        if (LOG.isDebugEnabled()) {
            LOG.debug("==> SessionClientFactory.tryLock()");
        }

        if (!leaderNode.isInitialized()) {
            if (lockServiceMissingWarned.compareAndSet(false, true)) {
                LOG.warn("Lock service is not initialized, skip leader election and act as Follower. "
                        + "Session auto start will NOT take effect on this node, so no worker can deploy the session. "
                        + "Inject LockService and call LeaderNode#finishInit before FlinkClient init "
                        + "(taier-scheduler ZkService does this in production). lockPath={}", lockPath);
            }
            return false;
        }

        boolean result;
        try {
            result = leaderNode.tryLock(lockPath, 1000, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            if (lockServiceErrorWarned.compareAndSet(false, true)) {
                LOG.error("Failed to acquire lock {} because of lock service error, act as Follower until next retry. "
                        + "This is logged once per failure period.", lockPath, e);
            }
            return false;
        }

        if (result) {
            // 恢复后重置标记，下次故障仍能提示
            lockServiceMissingWarned.set(false);
            lockServiceErrorWarned.set(false);
        } else {
            LOG.debug("Lock path {} is held by another worker, current node acts as Follower.", lockPath);
        }

        if (LOG.isDebugEnabled()) {
            LOG.debug("<== SessionClientFactory.tryLock()");
        }
        return result;
    }

    /**
     * release distribute lock
     */
    public void releaseLock() {
        LOG.debug("==> SessionClientFactory.releaseLock()");
        if (!isLeader.get()){
            return;
        }

        try {
            leaderNode.release(lockPath);
        } catch (Exception e) {
            LOG.error(" == SessionClientFactory.releaseLock failed.", e);

        }

        isLeader.set(false);
        LOG.debug("<== SessionClientFactory.releaseLock()");
    }
}
