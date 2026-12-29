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

import com.dtstack.taier.pluginapi.JarFileInfo;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.enums.ComputeType;
import com.dtstack.taier.pluginapi.enums.EDeployMode;
import com.dtstack.taier.pluginapi.enums.EJobType;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.pluginapi.leader.LeaderNode;
import com.dtstack.taier.pluginapi.leader.LockService;
import com.dtstack.taier.pluginapi.leader.LockTimeoutException;
import com.dtstack.taier.pluginapi.loader.DtClassLoader;
import com.dtstack.taier.pluginapi.pojo.CheckResult;
import com.dtstack.taier.pluginapi.pojo.JobResult;
import com.dtstack.taier.pluginapi.pojo.JudgeResult;
import com.dtstack.taier.pluginapi.pojo.ParamAction;
import com.dtstack.taier.pluginapi.util.MD5Util;
import com.dtstack.taier.pluginapi.util.PublicUtil;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.Closeable;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Flink 1.16 插件在真实 Hadoop/YARN 集群上的手动端到端验证入口。
 *
 * <p>该类刻意放在 test 源码目录且不带 JUnit 测试方法：常规 {@code mvn test} 只会编译它，
 * 不会连集群。所有会改动集群状态的用例都必须显式传 {@code --allow-mutating true}，
 * 避免误提交或误取消线上任务。</p>
 */
public class Flink116E2ERunner {

    static {
        // IDEA's direct main() launch may not inherit the worker's log4j configuration.
        // Install a console appender before any plugin classes initialize so startup failures are visible.
        org.apache.log4j.BasicConfigurator.configure();
        org.apache.log4j.Logger.getRootLogger().setLevel(org.apache.log4j.Level.INFO);
    }

    /** 插件类型名，决定 FlinkClient 内部按哪套集群适配逻辑初始化 */
    private static final String TYPE_NAME = "yarn3-hdfs3-flink116";

    /** 生产 worker 加载的插件包，相对工作目录，与 ClientFactory 的扫描范围一致 */
    private static final String PLUGIN_JAR = "worker-plugins/" + TYPE_NAME + "/" + TYPE_NAME + ".jar";

    private static final String DEFAULT_HADOOP_USER = "root";
    private static final long DEFAULT_TIMEOUT_MS = 120_000L;
    /** 单条结果明细的最大长度，防止异常堆栈或大 JSON 刷屏 */
    private static final int MAX_DETAIL_LENGTH = 2_000;
    /** 结果打印前脱敏，避免集群口令、keytab 路径出现在终端或日志文件里 */
    private static final Pattern SENSITIVE_VALUE = Pattern.compile(
            "(?i)(password|passwd|secret|token|principal|keytab)(\\s*[=:]\\s*)([^,;\\s}]+)");

    /**
     * 入口方法：先切换类加载器，再初始化前置资源，最后统一调用 FlinkClient。
     *
     * <p>必须在 Hadoop UGI / LeaderNode 之前换好：这些组件会按 TCCL 缓存 Hadoop 类，
     * 晚换会让测试进程先加载一套 IDEA 类，和生产 worker 的类加载路径不一致。</p>
     */
    public static void main(String[] args) throws Exception {
        Options options = Options.parse(args);
        if (options.help) {
            printUsage();
            return;
        }

        options.validate();
        ClassLoader originalClassLoader = Thread.currentThread().getContextClassLoader();
        ClassLoader runnerClassLoader = createRunnerClassLoader(originalClassLoader, options);
        Thread.currentThread().setContextClassLoader(runnerClassLoader);
        try {
            configureHadoopUser(options.hadoopUser);
            // session 模式选主依赖 LeaderNode，本地没有 ZK，需注入进程内锁
            initLeaderNode(options);

            Properties pluginInfo = buildPluginInfo(options);
            // 只有需要构造任务的用例才解析 job 文件，避免 status/log 之类被无关参数卡住
            JobClient jobClient = needsJob(options.testCase) ? buildJobClient(options, pluginInfo) : null;

            FlinkClient flinkClient = new FlinkClient();
            runStep("init", () -> {
                flinkClient.init(pluginInfo);
                return "mode=" + options.mode
                        + ", hadoopUser=" + options.hadoopUser
                        + ", flinkLibJarCount=" + countJars(options.flinkLibDir);
            });
            executeCase(flinkClient, options, pluginInfo, jobClient);
        } finally {
            // 无论成败都还原上下文类加载器，否则同一 JVM 内的后续调用会拿到被污染的 loader
            Thread.currentThread().setContextClassLoader(originalClassLoader);
            if (runnerClassLoader instanceof Closeable) {
                ((Closeable) runnerClassLoader).close();
            }
        }
    }

    /**
     * 按用例名分发到具体验证步骤。
     *
     * <p>统一在分发处拦截会改集群状态的用例，而不是散落在各步骤里，
     * 这样新增变更类用例时漏写开关的风险更小。</p>
     */
    private static void executeCase(
            FlinkClient client,
            Options options,
            Properties pluginInfo,
            JobClient jobClient) throws Exception {
        switch (options.testCase) {
            case INIT:
                return;
            case SLOTS:
                runSlots(client, jobClient);
                return;
            case GRAMMAR:
                runGrammar(client, jobClient);
                return;
            case SUBMIT:
                requireMutating(options);
                runSubmit(client, jobClient);
                // 提交后留出人工窗口：YARN 应用、Flink UI 拓扑只有活着的时候才看得到
                pauseIfNeeded("submit", options.pauseMs);
                return;
            case SUBMIT_JAR:
            case SUBMIT_SYNC:
                requireMutating(options);
                runSubmit(client, jobClient);
                pauseIfNeeded(options.testCase.value, options.pauseMs);
                return;
            case STATUS:
                runStatus(client, buildIdentifier(options, pluginInfo));
                return;
            case LOG:
                runStep("log", () -> client.getJobLog(buildIdentifier(options, pluginInfo)));
                return;
            case CHECKPOINT:
                runStep("checkpoint", () -> client.getCheckpoints(buildIdentifier(options, pluginInfo)));
                return;
            case CANCEL:
                requireMutating(options);
                // 取消前先停：没有"取消前长什么样"的对照，取消结果正确与否无法判断
                pauseIfNeeded("cancel", options.pauseMs);
                runStep("cancel", () -> client.cancelJob(buildIdentifier(options, pluginInfo)).getJsonStr());
                return;
            case ALL:
                requireMutating(options);
                runSlots(client, jobClient);
                runGrammar(client, jobClient);
                JobResult submitResult = runSubmit(client, jobClient);
                // 后续步骤一律复用真实提交返回的 ID，不再依赖命令行占位符
                JobIdentifier submittedJob = buildSubmittedIdentifier(options, pluginInfo, jobClient, submitResult);
                pauseIfNeeded("submit", options.pauseMs);
                runStatus(client, submittedJob);
                runStep("log", () -> client.getJobLog(submittedJob));
                runStep("checkpoint", () -> client.getCheckpoints(submittedJob));
                // 自动链路里必须给取消留出观察窗口，否则刚提交就被杀掉，看不到运行态
                pauseIfNeeded("cancel", options.pauseMs);
                runStep("cancel", () -> client.cancelJob(submittedJob).getJsonStr());
                return;
            default:
                throw new IllegalArgumentException("Unsupported case: " + options.testCase);
        }
    }

    /** 验证资源判断：只打印判定结果与原因，不修改任何集群状态 */
    private static void runSlots(FlinkClient client, JobClient jobClient) throws Exception {
        runStep("slots", () -> {
            JudgeResult result = client.judgeSlots(jobClient);
            return "result=" + result.getResult() + ", reason=" + result.getReason();
        });
    }

    /** 验证 SQL 语法检查：合法与非法各跑一次，非法用例靠这里暴露报错信息是否可读 */
    private static void runGrammar(FlinkClient client, JobClient jobClient) throws Exception {
        runStep("grammar", () -> {
            CheckResult result = client.grammarCheck(jobClient);
            return "result=" + result.isResult() + ", error=" + result.getErrorMsg();
        });
    }

    /**
     * 提交任务并校验返回值。
     *
     * <p>这里提前断言 engineJobId 非空：后续 status/log/cancel 全部依赖它，
     * 在提交处失败比在后面几步拿到空指针更容易定位。</p>
     */
    private static JobResult runSubmit(FlinkClient client, JobClient jobClient) throws Exception {
        return runStep("submit", () -> {
            JobResult result = client.submitJob(jobClient);
            String engineJobId = result.getData(JobResult.EXT_ID_KEY);
            if (isBlank(engineJobId)) {
                throw new IllegalStateException("Submit did not return an engine job id: " + result.getMsgInfo());
            }
            return result;
        });
    }

    /** 查询任务状态：null 也要打印出来，避免把"查不到"误判成"正常" */
    private static void runStatus(FlinkClient client, JobIdentifier identifier) throws Exception {
        runStep("status", () -> {
            TaskStatus status = client.getJobStatus(identifier);
            return status == null ? "null" : status.name();
        });
    }

    /**
     * 把控制台下发的插件 JSON 转换成 FlinkClient.init 需要的 Properties。
     *
     * <p>直接复用线上配置而不是另造一份：验证目标就是"控制台真实配置能否驱动 1.16 集群"，
     * 自造配置会掩盖配置项缺失或新旧 key 不兼容的问题。</p>
     */
    @SuppressWarnings("unchecked")
    private static Properties buildPluginInfo(Options options) throws Exception {
        String configText = readUtf8(options.configFile);
        Map<String, Object> root = PublicUtil.jsonStrToObject(configText, Map.class);
        Object selectedMode = root.get(options.mode);
        if (!(selectedMode instanceof Map)) {
            throw new IllegalArgumentException("Missing object config for mode: " + options.mode);
        }

        Map<String, Object> config = new LinkedHashMap<>((Map<String, Object>) selectedMode);
        // 这三项由运行环境决定，覆盖配置文件里的值，避免本地调试串到线上目录
        config.put("clusterMode", options.mode);
        config.put("typeName", TYPE_NAME);
        config.put("flinkLibDir", options.flinkLibDir.toAbsolutePath().normalize().toString());
        config.put("hadoopConf", loadHadoopConfiguration(options.hadoopConfDir));
        config.put("yarnConf", loadXmlProperties(options.hadoopConfDir.resolve("yarn-site.xml")));

        // 线上 JSON 仍在用 flinkx 旧 key，插件代码只认 chunjun，这里做一次兼容映射
        copyLegacyKey(config, "flinkxDistDir", "chunjunDistDir");
        copyLegacyKey(config, "remoteFlinkxDistDir", "remoteChunjunDistDir");
        if (options.chunjunDistDir != null) {
            config.put("chunjunDistDir", options.chunjunDistDir.toAbsolutePath().normalize().toString());
        }

        // 队列可能来自 queue 或 yarn.application.queue，两处都空时兜底 default，否则提交会被拒
        String configuredQueue = stringValue(config.get("queue"));
        if (isBlank(configuredQueue)) {
            configuredQueue = stringValue(config.get("yarn.application.queue"));
        }
        config.put("queue", isBlank(options.queue) ? defaultIfBlank(configuredQueue, "default") : options.queue);
        if (!isBlank(options.cluster)) {
            config.put("cluster", options.cluster);
        }

        Properties properties = new Properties();
        properties.putAll(config);
        // 插件侧用 md5 判断配置是否变更（决定是否重建会话），缺了会走错缓存分支
        properties.setProperty("md5sum", MD5Util.getMd5String(PublicUtil.objToString(config)));
        return properties;
    }

    /** 合并三份 Hadoop 配置，顺序决定覆盖关系：hive 最后，保证 Hive 相关项以 hive-site 为准 */
    private static Map<String, Object> loadHadoopConfiguration(Path directory) throws Exception {
        Map<String, Object> values = new LinkedHashMap<>();
        values.putAll(loadXmlProperties(directory.resolve("core-site.xml")));
        values.putAll(loadXmlProperties(directory.resolve("hdfs-site.xml")));
        values.putAll(loadXmlProperties(directory.resolve("hive-site.xml")));
        return values;
    }

    /**
     * 解析 Hadoop 风格的 XML 配置为 Map。
     *
     * <p>显式关闭 DTD 与外部实体：配置文件来自集群环境，属于外部输入，
     * 默认开启 XXE 会让本地验证进程去访问任意地址。</p>
     */
    private static Map<String, Object> loadXmlProperties(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);

        Document document = factory.newDocumentBuilder().parse(file.toFile());
        NodeList properties = document.getElementsByTagName("property");
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < properties.getLength(); i++) {
            Element property = (Element) properties.item(i);
            String name = childText(property, "name");
            String value = childText(property, "value");
            if (!isBlank(name)) {
                result.put(name.trim(), value == null ? "" : value.trim());
            }
        }
        return result;
    }

    /** 取单个子标签文本；缺失返回 null 而不是空串，便于上层区分"没配"和"配了空值" */
    private static String childText(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagName(tagName);
        return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent();
    }

    /**
     * 从 job 文件构造 JobClient。
     *
     * <p>只填控制台真实会下发的字段；jobId/jobName 为空时补一个时间戳后缀，
     * 否则插件侧生成工作目录和 YARN 应用名时会拿到空串。</p>
     */
    @SuppressWarnings("unchecked")
    private static JobClient buildJobClient(Options options, Properties pluginInfo) throws Exception {
        if (options.jobFile == null) {
            throw new IllegalArgumentException("--job-file is required for case " + options.testCase.value);
        }

        Map<String, Object> params = PublicUtil.jsonStrToObject(readUtf8(options.jobFile), Map.class);
        Object syncJob = params.remove("syncJob");
        ParamAction action = PublicUtil.mapToObject(params, ParamAction.class);
        JobClient jobClient = new JobClient(action);
        jobClient.setJobType(options.jobType);
        jobClient.setComputeType(options.computeType);
        jobClient.setDeployMode(deployMode(options.mode));
        jobClient.setPluginInfo(PublicUtil.objToString(pluginInfo));
        jobClient.setQueueName(stringValue(pluginInfo.get("queue")));

        if (jobClient.getConfProperties() == null) {
            jobClient.setConfProperties(new Properties());
        }
        if (isBlank(jobClient.getJobId())) {
            jobClient.setJobId("flink116-e2e-" + System.currentTimeMillis());
        }
        if (isBlank(jobClient.getJobName())) {
            jobClient.setJobName(jobClient.getJobId());
        }
        if (options.jobType == EJobType.MR) {
            Path jarPath = options.userJar == null
                    ? Flink116E2EJarJob.createFixtureJar()
                    : options.userJar.toAbsolutePath().normalize();
            JarFileInfo jar = new JarFileInfo();
            jar.setJarPath(jarPath.toString());
            jar.setMainClass(defaultIfBlank(options.mainClass,
                    options.userJar == null ? Flink116E2EJarJob.class.getName() : null));
            jobClient.setCoreJarInfo(jar);
            System.out.println("E2E_JAR_FIXTURE path=" + jarPath + ", mainClass=" + jar.getMainClass());
        } else if (options.jobType == EJobType.SYNC) {
            if (!(syncJob instanceof Map)) {
                throw new IllegalArgumentException("SYNC job file must contain a syncJob object");
            }
            String encodedSyncJob = URLEncoder.encode(PublicUtil.objToString(syncJob), StandardCharsets.UTF_8.name());
            jobClient.setClassArgs("-job " + encodedSyncJob);
        }
        return jobClient;
    }

    /**
     * 用命令行显式给出的 ID 构造 JobIdentifier，供 status/log/checkpoint/cancel 使用。
     *
     * <p>perjob 模式必须同时提供 applicationId：作业终止后只能靠 YARN 应用状态兜底，
     * 缺了它就只能得到"未知状态"。</p>
     */
    private static JobIdentifier buildIdentifier(Options options, Properties pluginInfo) {
        if (isBlank(options.engineJobId)) {
            throw new IllegalArgumentException("--engine-job-id is required for case " + options.testCase.value);
        }
        if ("perjob".equals(options.mode) && isBlank(options.applicationId)) {
            throw new IllegalArgumentException("--application-id is required in perjob mode");
        }
        return newIdentifier(
                options,
                pluginInfo,
                options.engineJobId,
                options.applicationId,
                defaultIfBlank(options.jobId, "flink116-e2e-query"));
    }

    /**
     * 从提交结果反推 JobIdentifier，供 all 用例串起后续步骤。
     *
     * <p>提交返回的两个 ID 含义不同：EXT_ID_KEY 是 Flink jobId，JOB_ID_KEY 是 YARN 应用 id，
     * 两者都要落进 identifier，否则取消和状态查询会走不同分支。</p>
     */
    private static JobIdentifier buildSubmittedIdentifier(
            Options options,
            Properties pluginInfo,
            JobClient jobClient,
            JobResult submitResult) {
        String applicationId = submitResult.getData(JobResult.JOB_ID_KEY);
        String engineJobId = submitResult.getData(JobResult.EXT_ID_KEY);
        if (isBlank(engineJobId)) {
            throw new IllegalStateException("Submit result has no engine job id");
        }
        if ("perjob".equals(options.mode) && isBlank(applicationId)) {
            throw new IllegalStateException("Per-job submit result has no application id");
        }
        return newIdentifier(options, pluginInfo, engineJobId, applicationId, jobClient.getJobId());
    }

    /**
     * 统一装配 JobIdentifier。
     *
     * <p>version 固定 1.16、archive 目录取自插件配置：作业结束后 REST 已失效，
     * 插件要能回落到 job archive 读最后状态，缺了 archive 目录就只能返回未知。</p>
     */
    private static JobIdentifier newIdentifier(
            Options options,
            Properties pluginInfo,
            String engineJobId,
            String applicationId,
            String jobId) {
        JobIdentifier identifier = new JobIdentifier(
                engineJobId,
                applicationId,
                jobId,
                0L,
                0,
                deployMode(options.mode),
                0L,
                serializePluginInfo(pluginInfo),
                "1.16",
                stringValue(pluginInfo.get("queue")));
        identifier.setTimeout(options.timeoutMs);
        identifier.setForceCancel(options.forceCancel);
        identifier.setArchiveFsDir(stringValue(pluginInfo.get("jobmanager.archive.fs.dir")));
        return identifier;
    }

    /** 初始化 LeaderNode：local 时注入进程内锁，否则保持未初始化（角色恒为 Follower） */
    private static void initLeaderNode(Options options) {
        if (!"local".equals(options.leader)) {
            return;
        }
        LeaderNode.getInstance().setLockService(new LocalLockService());
        LeaderNode.getInstance().finishInit();
        System.out.println("LEADER_INIT scope=local in-process lock service installed");
    }

    /** 进程内锁，仅用于本地 E2E，不跨进程，生产仍用 ZK 实现 */
    private static final class LocalLockService implements LockService {

        private final Map<String, Boolean> holders = new ConcurrentHashMap<>();

        @Override
        public void execWithLock(String lockName, Runnable runnable) {
            if (!tryLock(lockName, 0, TimeUnit.MILLISECONDS)) {
                throw new LockTimeoutException("lock is held: " + lockName);
            }
            try {
                runnable.run();
            } finally {
                release(lockName);
            }
        }

        @Override
        public boolean tryLock(String lockName, int time, TimeUnit timeUnit) {
            return holders.putIfAbsent(lockName, Boolean.TRUE) == null;
        }

        @Override
        public void release(String lockName) {
            holders.remove(lockName);
        }
    }

    /**
     * 提交与语法校验用例改用生产同款 {@link DtClassLoader}，让 TCCL 与 worker 一致：
     * {@code FlinkClient.init} 会自行把 chunjun-core 注入，父级则由插件包提供兼容类。
     * 只读用例沿用轻量加载器，避免没有插件配置时初始化失败。
     */
    private static ClassLoader createRunnerClassLoader(ClassLoader parent, Options options) throws Exception {
        if (needsChunjun(options.testCase)) {
            // 保留原有参数校验，核心 jar 仍由 FlinkClient.init 注入（与生产一致）
            findChunjunCoreJar(options.chunjunDistDir);
            Path pluginJar = Paths.get(PLUGIN_JAR);
            URL[] urls = Files.isRegularFile(pluginJar)
                    ? new URL[]{pluginJar.toUri().toURL()}
                    : new URL[0];
            if (urls.length == 0) {
                System.out.println("E2E_WARN plugin jar not found: " + pluginJar.toAbsolutePath().normalize());
            }
            return new E2EDtClassLoader(urls, parent);
        }
        return new RunnerClassLoader(new URL[0], parent);
    }

    /** 定位 chunjun-core；同时兼容 flinkx-core 命名，方便联调期新旧发行包混用 */
    private static Path findChunjunCoreJar(Path directory) throws Exception {
        if (directory == null) {
            throw new IllegalArgumentException(
                    "--chunjun-dist is required for grammar, SQL/SYNC submit and all cases");
        }
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".jar")
                                && (name.startsWith("chunjun-core") || name.startsWith("flinkx-core"));
                    })
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "No chunjun-core or flinkx-core jar found in " + directory));
        }
    }

    /**
     * 切换 Hadoop 身份：只设置 HADOOP_USER_NAME，让 UGI 由插件在生产同款加载器下初始化，
     * 避免测试进程提前用 IDEA 加载器缓存一套 Hadoop 类。
     */
    private static void configureHadoopUser(String user) {
        System.setProperty("HADOOP_USER_NAME", user);
    }

    /**
     * 执行单个验证步骤并输出统一格式的结果行。
     *
     * <p>异常照常抛出：既要让 grep 能定位失败步骤，也要让后续步骤不被静默执行。</p>
     */
    private static <T> T runStep(String step, Callable<T> callable) throws Exception {
        long started = System.nanoTime();
        try {
            T result = callable.call();
            printResult(step, "PASS", started, summarize(result));
            return result;
        } catch (Exception e) {
            printResult(step, "FAIL", started, e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e;
        }
    }

    /** 输出机器可解析的单行结果（step/status/elapsedMs/detail），便于批量收集验证结论 */
    private static void printResult(String step, String status, long started, String detail) {
        long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
        System.out.println("E2E_RESULT step=" + step
                + " status=" + status
                + " elapsedMs=" + elapsedMs
                + " detail=" + sanitize(detail));
    }

    /** JobResult 转成完整 JSON，失败排查时需要看到里面的错误码与提示 */
    private static String summarize(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof JobResult) {
            return ((JobResult) value).getJsonStr();
        }
        return String.valueOf(value);
    }

    /** 去换行 + 脱敏 + 截断：保证一条结果恒为单行，且不会把口令写进终端或日志 */
    private static String sanitize(String value) {
        String normalized = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ');
        normalized = SENSITIVE_VALUE.matcher(normalized).replaceAll("$1$2***");
        return normalized.length() <= MAX_DETAIL_LENGTH
                ? normalized
                : normalized.substring(0, MAX_DETAIL_LENGTH) + "...<truncated>";
    }

    /** 变更类用例的统一闸门，防止误传参数把验证脚本当成线上操作工具使用 */
    private static void requireMutating(Options options) {
        if (!options.allowMutating) {
            throw new IllegalArgumentException(
                    "Case " + options.testCase.value + " changes cluster state; add --allow-mutating true");
        }
    }

    /**
     * 在需要人工核实的节点悬停指定时长。
     *
     * <p>提交与取消都是"结果不可逆、中间态最值钱"的动作：应用是否真的起来了、
     * 拓扑是否与 SQL 一致、取消前会话是否还活着，这些只能在窗口期内上 YARN/Flink UI 确认。
     * 默认 0 表示不停，保证批量回归仍可全自动跑。</p>
     */
    private static void pauseIfNeeded(String stage, long pauseMs) {
        if (pauseMs <= 0) {
            return;
        }
        long deadline = System.currentTimeMillis() + pauseMs;
        System.out.println("E2E_PAUSE stage=" + stage + " pauseMs=" + pauseMs
                + " hint=请到 YARN RM(18088) 与 Flink UI 核实，窗口结束后自动继续");
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                break;
            }
            System.out.println("E2E_PAUSE stage=" + stage + " remainingMs=" + remaining);
            try {
                Thread.sleep(Math.min(5_000L, remaining));
            } catch (InterruptedException e) {
                // 中断意味着用户主动放弃等待，保留中断标记并中止后续步骤，避免带着未知状态继续取消
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Pause interrupted at stage " + stage, e);
            }
        }
        System.out.println("E2E_PAUSE stage=" + stage + " status=resumed");
    }

    /** 只有需要具体任务的用例才解析 job 文件，其余用例仅靠 --engine-job-id 即可运行 */
    private static boolean needsJob(TestCase testCase) {
        return testCase == TestCase.SLOTS
                || testCase == TestCase.GRAMMAR
                || testCase == TestCase.SUBMIT
                || testCase == TestCase.SUBMIT_JAR
                || testCase == TestCase.SUBMIT_SYNC
                || testCase == TestCase.ALL;
    }

    /** 语法校验与提交依赖 chunjun-core，缺了它这两类用例只会得到无意义的加载失败 */
    private static boolean needsChunjun(TestCase testCase) {
        return testCase == TestCase.GRAMMAR
                || testCase == TestCase.SUBMIT
                || testCase == TestCase.SUBMIT_SYNC
                || testCase == TestCase.ALL;
    }

    /** 命令行 mode 只有 session/perjob 两种语义，其余值按 perjob 处理与主流程保持一致 */
    private static int deployMode(String mode) {
        return "session".equals(mode)
                ? EDeployMode.SESSION.getType()
                : EDeployMode.PERJOB.getType();
    }

    /** 统计 flink lib 下的 jar 数，用于确认插件扫描到的运行时依赖是否完整 */
    private static long countJars(Path directory) throws Exception {
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".jar")).count();
        }
    }

    /** 旧 key 兼容：仅当新 key 缺失时回填，避免把用户显式配置的新值覆盖掉 */
    private static void copyLegacyKey(Map<String, Object> config, String legacyKey, String currentKey) {
        if (!config.containsKey(currentKey) && config.containsKey(legacyKey)) {
            config.put(currentKey, config.get(legacyKey));
        }
    }

    /** 统一按 UTF-8 读取，中文 SQL 与中文路径在默认编码下会被读坏 */
    private static String readUtf8(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /** JobIdentifier 需要字符串形式的插件配置；序列化失败说明配置不可用，直接中断更安全 */
    private static String serializePluginInfo(Properties pluginInfo) {
        try {
            return PublicUtil.objToString(pluginInfo);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize plugin info", e);
        }
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String defaultIfBlank(String value, String defaultValue) {
        return isBlank(value) ? defaultValue : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /** 打印参数说明；不带参数或 --help 时使用，避免使用者去翻 README 猜参数 */
    private static void printUsage() {
        System.out.println("Usage: Flink116E2ERunner");
        System.out.println("  --mode session|perjob");
        System.out.println("  --case init|slots|grammar|submit|submit-jar|submit-sync|status|log|checkpoint|cancel|all");
        System.out.println("  --config <online63_FLINK116.json>");
        System.out.println("  --hadoop-conf <directory containing core/hdfs/yarn/hive-site.xml>");
        System.out.println("  --flink-lib <Flink 1.16 lib directory>");
        System.out.println("  [--chunjun-dist <directory>] required by grammar/SQL/SYNC submit/all");
        System.out.println("  [--job-file <ParamAction JSON>] required by slots/grammar/submit/submit-jar/submit-sync/all");
        System.out.println("  [--job-type SQL|SYNC|MR] [--compute-type STREAM|BATCH]");
        System.out.println("  [--jar <user jar>] [--main-class <class>] optional for submit-jar; fixture generated when omitted");
        System.out.println("  [--engine-job-id <id>] [--application-id <id>] [--job-id <id>]");
        System.out.println("  [--queue <name>] [--cluster <name>] [--hadoop-user root]");
        System.out.println("  [--timeout-ms 120000] [--force-cancel false]");
        System.out.println("  [--pause-ms 0] pause after submit / before cancel for manual verification");
        System.out.println("  [--allow-mutating true] required by submit/submit-jar/submit-sync/cancel/all");
        System.out.println("  [--leader none|local] local installs an in-process lock so session mode can deploy a session");
    }

    /** 用例枚举；命令行值统一小写比较，减少手工输入大小写带来的误导性失败 */
    private enum TestCase {
        INIT("init"),
        SLOTS("slots"),
        GRAMMAR("grammar"),
        SUBMIT("submit"),
        SUBMIT_JAR("submit-jar"),
        SUBMIT_SYNC("submit-sync"),
        STATUS("status"),
        LOG("log"),
        CHECKPOINT("checkpoint"),
        CANCEL("cancel"),
        ALL("all");

        private final String value;

        TestCase(String value) {
            this.value = value;
        }

        /** 未知用例直接报错而不是回落到默认值，避免拼错参数却"成功"跑完另一个用例 */
        private static TestCase from(String value) {
            for (TestCase testCase : values()) {
                if (testCase.value.equalsIgnoreCase(value)) {
                    return testCase;
                }
            }
            throw new IllegalArgumentException("Unsupported --case: " + value);
        }
    }

    /**
     * 生产 DtClassLoader 的测试变体：IDE 的父加载器自带 Hadoop/SLF4J，
     * 这两类必须走 parent-first，否则同一接口会被两套加载器定义。
     * Flink table 相关类保持 child-first，确保覆盖真实提交路径。
     */
    private static final class E2EDtClassLoader extends DtClassLoader {

        private E2EDtClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            ClassLoader parent = getParent();
            if (parent != null
                    && (name.startsWith("org.apache.hadoop.") || name.startsWith("org.slf4j."))) {
                Class<?> clazz = parent.loadClass(name);
                if (resolve) {
                    resolveClass(clazz);
                }
                return clazz;
            }
            return super.loadClass(name, resolve);
        }
    }

    /**
     * 只读用例的轻量加载器：不进入 URLClassLoader 体系，避免 FlinkClient.init
     * 在没有 chunjun 配置的用例里改写 DtClassLoader 的类路径。
     * 提交与语法校验用例已改用生产同款 DtClassLoader。
     */
    private static final class RunnerClassLoader extends ClassLoader implements Closeable {

        private final URLClassLoader urlClassLoader;

        private RunnerClassLoader(URL[] urls, ClassLoader parent) {
            this(new URLClassLoader(urls, parent));
        }

        /** 以已构造好的 URLClassLoader 为父级，保持委托链与关闭能力分离 */
        private RunnerClassLoader(URLClassLoader urlClassLoader) {
            super(urlClassLoader);
            this.urlClassLoader = urlClassLoader;
        }

        /** 关闭底层 URLClassLoader，释放对 jar 的文件句柄，否则重跑时无法覆盖同名包 */
        @Override
        public void close() throws IOException {
            urlClassLoader.close();
        }
    }

    /** 命令行参数容器；解析与校验都放在这里，主流程只消费校验过的值 */
    private static final class Options {

        /** 白名单式校验：拼错的参数直接报错，避免被静默忽略后按默认值跑出误导性结论 */
        private static final Set<String> KNOWN_OPTIONS = Collections.unmodifiableSet(new TreeSet<>(Arrays.asList(
                "mode", "case", "config", "hadoop-conf", "flink-lib", "chunjun-dist",
                "job-file", "job-type", "compute-type", "jar", "main-class", "engine-job-id",
                "application-id", "job-id", "queue", "cluster", "hadoop-user", "timeout-ms",
                "force-cancel", "allow-mutating", "pause-ms", "leader")));

        private boolean help;
        private String mode;
        private TestCase testCase;
        private Path configFile;
        private Path hadoopConfDir;
        private Path flinkLibDir;
        private Path chunjunDistDir;
        private Path jobFile;
        private EJobType jobType;
        private ComputeType computeType;
        private Path userJar;
        private String mainClass;
        private String engineJobId;
        private String applicationId;
        private String jobId;
        private String queue;
        private String cluster;
        private String hadoopUser;
        private long timeoutMs;
        private boolean forceCancel;
        private boolean allowMutating;
        /** 提交后 / 取消前的人工核实窗口，0 表示不停 */
        private long pauseMs;
        /** 选主方式：none 不初始化 LeaderNode（角色恒为 Follower），local 注入进程内锁服务用于本地拉起 session */
        private String leader;

        /** 只解析不校验：先拿到 --help 与原始值，校验交给 validate，便于给出针对性提示 */
        private static Options parse(String[] args) {
            Options result = new Options();
            if (args.length == 1 && "--help".equals(args[0])) {
                result.help = true;
                return result;
            }
            if (args.length % 2 != 0) {
                throw new IllegalArgumentException("Arguments must be --key value pairs; use --help for usage");
            }

            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < args.length; i += 2) {
                if (!args[i].startsWith("--")) {
                    throw new IllegalArgumentException("Expected option but found: " + args[i]);
                }
                String key = args[i].substring(2);
                if (!KNOWN_OPTIONS.contains(key)) {
                    throw new IllegalArgumentException("Unknown option: --" + key);
                }
                values.put(key, args[i + 1]);
            }

            result.mode = lower(values.get("mode"));
            result.testCase = TestCase.from(defaultIfBlank(values.get("case"), "init"));
            result.configFile = path(values.get("config"));
            result.hadoopConfDir = path(values.get("hadoop-conf"));
            result.flinkLibDir = path(values.get("flink-lib"));
            result.chunjunDistDir = path(values.get("chunjun-dist"));
            result.jobFile = path(values.get("job-file"));
            result.jobType = EJobType.valueOf(defaultIfBlank(values.get("job-type"), "SQL").toUpperCase(Locale.ROOT));
            result.computeType = ComputeType.valueOf(defaultIfBlank(values.get("compute-type"), "STREAM").toUpperCase(Locale.ROOT));
            result.userJar = path(values.get("jar"));
            result.mainClass = values.get("main-class");
            result.engineJobId = values.get("engine-job-id");
            result.applicationId = values.get("application-id");
            result.jobId = values.get("job-id");
            result.queue = values.get("queue");
            result.cluster = values.get("cluster");
            result.hadoopUser = defaultIfBlank(values.get("hadoop-user"), DEFAULT_HADOOP_USER);
            result.timeoutMs = Long.parseLong(defaultIfBlank(values.get("timeout-ms"), String.valueOf(DEFAULT_TIMEOUT_MS)));
            result.forceCancel = Boolean.parseBoolean(defaultIfBlank(values.get("force-cancel"), "false"));
            result.allowMutating = Boolean.parseBoolean(defaultIfBlank(values.get("allow-mutating"), "false"));
            result.pauseMs = Long.parseLong(defaultIfBlank(values.get("pause-ms"), "0"));
            result.leader = lower(defaultIfBlank(values.get("leader"), "none"));
            return result;
        }

        /**
         * 在连集群之前把所有前置资源检查完。
         *
         * <p>失败点尽量前移：flink-dist 缺失、Hadoop 配置不全这类问题若留到 init 之后才发现，
         * 会被插件内部异常包装，排查成本远高于在这里直接报路径。</p>
         */
        private void validate() {
            if (!"session".equals(mode) && !"perjob".equals(mode)) {
                throw new IllegalArgumentException("--mode must be session or perjob");
            }
            if (!"none".equals(leader) && !"local".equals(leader)) {
                throw new IllegalArgumentException("--leader must be none or local");
            }
            if (testCase == TestCase.SUBMIT_JAR && jobType != EJobType.MR) {
                throw new IllegalArgumentException("--case submit-jar requires --job-type MR");
            }
            if (testCase == TestCase.SUBMIT_SYNC && jobType != EJobType.SYNC) {
                throw new IllegalArgumentException("--case submit-sync requires --job-type SYNC");
            }
            if ((testCase == TestCase.GRAMMAR || testCase == TestCase.SUBMIT || testCase == TestCase.ALL)
                    && jobType != EJobType.SQL) {
                throw new IllegalArgumentException("--case " + testCase.value + " requires --job-type SQL");
            }
            requireReadableFile(configFile, "--config");
            requireDirectory(hadoopConfDir, "--hadoop-conf");
            requireDirectory(flinkLibDir, "--flink-lib");
            for (String file : Arrays.asList("core-site.xml", "hdfs-site.xml", "yarn-site.xml", "hive-site.xml")) {
                requireReadableFile(hadoopConfDir.resolve(file), "Hadoop config " + file);
            }
            // 版本号写死在校验里，防止拿 1.12 的 lib 目录跑 1.16 插件得出错误结论
            if (!Files.isRegularFile(flinkLibDir.resolve("flink-dist-1.16.2.jar"))) {
                throw new IllegalArgumentException("flink-dist-1.16.2.jar is missing from " + flinkLibDir);
            }
            if (needsJob(testCase)) {
                requireReadableFile(jobFile, "--job-file");
            }
            if (needsChunjun(testCase)) {
                requireDirectory(chunjunDistDir, "--chunjun-dist");
            }
            if (userJar != null) {
                requireReadableFile(userJar, "--jar");
            }
            if (timeoutMs <= 0) {
                throw new IllegalArgumentException("--timeout-ms must be greater than zero");
            }
            // 负数暂停没有语义，早失败比在后面某个步骤里莫名卡住更好排查
            if (pauseMs < 0) {
                throw new IllegalArgumentException("--pause-ms must not be negative");
            }
        }

        private static void requireReadableFile(Path path, String name) {
            if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path)) {
                throw new IllegalArgumentException(name + " must be a readable file: " + path);
            }
        }

        private static void requireDirectory(Path path, String name) {
            if (path == null || !Files.isDirectory(path) || !Files.isReadable(path)) {
                throw new IllegalArgumentException(name + " must be a readable directory: " + path);
            }
        }

        private static Path path(String value) {
            return isBlank(value) ? null : Paths.get(value);
        }

        private static String lower(String value) {
            return value == null ? null : value.toLowerCase(Locale.ROOT);
        }
    }
}
