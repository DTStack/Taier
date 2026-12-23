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


package com.dtstack.taier.flink.constant;

import org.apache.flink.configuration.ConfigOption;
import sun.security.action.GetPropertyAction;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;

import static java.security.AccessController.doPrivileged;
import static org.apache.flink.configuration.ConfigOptions.key;

/**
 * Flink 插件使用的常量集合：配置键、REST 路径模板、资源下限与默认值，
 * 集中定义避免各模块字面量漂移
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class ConfigConstant {

    // ------------------------------------------------------------------------
    // General Configs
    // ------------------------------------------------------------------------

    /** 拼接 session 应用名等名称时的分隔符 */
    public static final String SPLIT = "_";
    /** 当前系统文件分隔符，拼接本地路径用 */
    public static final String SP = File.separator;
    /** worker 进程工作目录 */
    public static final String USER_DIR = System.getProperty("user.dir");
    /** 任务临时目录，提交期的 jar 与资源文件都落在这里，提交结束即清理 */
    public static final String TMP_DIR = USER_DIR + SP + "tmp";
    /** 系统临时目录，供第三方库使用 */
    public static final Path IO_TMP_DIR = Paths.get(doPrivileged(new GetPropertyAction("java.io.tmpdir")));

    public static final String LOG_LEVEL_KEY = "logLevel";
    /** SQL 任务 env 并行度配置键，同时参与集群规格与资源校验计算 */
    public static final String SQL_ENV_PARALLELISM = "sql.env.parallelism";
    /** MR 任务整体并行度配置键 */
    public static final String MR_JOB_PARALLELISM = "mr.job.parallelism";
    public static final String FLINK_TASK_RUN_MODE_KEY = "flinkTaskRunMode";
    /** 从 savepoint 恢复时是否允许丢弃无法映射的状态 */
    public static final String FLINK_JOB_ALLOWNONRESTOREDSTATE_KEY = "allowNonRestoredState";

    /**
     * akka configuration
     */
    public static final ConfigOption<String> AKKA_ASK_TIMEOUT = key("akka.ask.timeout")
            .stringType()
            .defaultValue("50 s");
    public static final ConfigOption<String> AKKA_CLIENT_TIMEOUT = key("akka.client.timeout")
            .stringType()
            .defaultValue("300 s");
    public static final ConfigOption<String> AKKA_TCP_TIMEOUT = key("akka.tcp.timeout")
            .stringType()
            .defaultValue("60 s");

    /** 日志归类时标识 JobManager 组件 */
    public static final String JOBMANAGER_COMPONEN = "jobmanager";
    /** 日志归类时标识 TaskManager 组件 */
    public static final String TASKMANAGER_COMPONEN = "taskmanager";

    /**
     * session check configuration
     */
    public static final String  SESSION_CHECK_JAR_NAME= "dt-flink-check.jar";
    public static final String  SESSION_CHECK_MAIN_CLASS= "com.dtstack.taier.flink.check.FlinkSessionCheck";
    /** 探测 jar 默认目录，相对进程工作目录；不要加前导 "/"，否则会被当作绝对路径 */
    public static final String DEFAULT_SESSION_CHECK_PATH = "worker-plugins/flinkcommon";

    /** hadoop 配置序列化后的键，随作业下发到集群端 */
    public static final String HADOOP_CONF_BYTES_KEY = "hadoop.conf.bytes";
    /** yarn 配置序列化后的键，随作业下发到集群端 */
    public static final String YARN_CONF_BYTES_KEY = "yarn.conf.bytes";

    public static final String CHILD_FIRST_LOADER_PATTERNS = "classloader.child-first-patterns";
    /**
     * 指定具体child loader类的全类名，使用;号分隔。
     *
     * <p>这些类即使命中 {@code classloader.parent-first-patterns.default} 的
     * {@code org.apache.flink.} 前缀，也强制从用户包加载。
     * {@code FactoryUtil} 由 Worker 加载，供 Planner 和 Chunjun Main 共享。</p>
     */
    public static final String CHILD_FIRST_LOADER_PATTERNS_DEFAULT = "org.apache.flink.table.planner.plan.QueryOperationConverter;org.apache.flink.streaming.api.graph.StreamGraph;org.apache.flink.streaming.api.functions.async.RichAsyncFunction;org.apache.flink.runtime.execution.librarycache.FlinkUserCodeClassLoaders;org.apache.flink.table.planner.plan.nodes.common.CommonLookupJoin;org.apache.flink.table.planner.plan.nodes.common.CommonPhysicalTableSourceScan";

    // prefix name of class that should be loaded by DtClassloader
    public static final String PARENT_FIRST_LOADER_PATTERNS_DEFAULT = "com.fasterxml.jackson.;com.dtstack.flinkx.util.FactoryHelper;org.codehaus.;com.dtstack.chunjun.util.FactoryHelper";

    /** prometheus 上报时的任务名，统一用任务 id 便于按任务维度聚合指标 */
    public static final String KEY_PROMGATEWAY_JOBNAME = "metrics.reporter.promgateway.jobName";

    // ------------------------------------------------------------------------
    // Resource Configs
    // ------------------------------------------------------------------------
    /** jobManager 内存下限，防止用户配过小导致起不来 */
    public static final int MIN_JM_MEMORY = 1024;
    /** taskManager 内存下限，Flink 自身运行也需要足够堆外内存 */
    public static final int MIN_TM_MEMORY = 2048;

    public final static String DEFAULT_JOBMANAGER_MEMORY = "1g";

    public final static String DEFAULT_TASKMANAGER_MEMORY = "2g";

    public static final String CONTAINER = "container";

    // ------------------------------------------------------------------------
    // yarn Configs
    // ------------------------------------------------------------------------
    public static final ConfigOption<Integer> YARN_APPLICATION_ATTEMPTS =
            key("yarn.application-attempts")
                    .intType()
                    .defaultValue(3);

    public static final ConfigOption<Integer> YARN_APPLICATION_ATTEMPT_FAILURES_VALIDITY_INTERVAL =
            key("yarn.application-attempt-failures-validity-interval")
                    .intType()
                    .defaultValue(3600000);



    // ------------------------------------------------------------------------
    // Plugin Load Configs
    // ------------------------------------------------------------------------
    /**
     * flinkx core jar prefix
     */
    public static final String FLINKX_CORE_JAR_PREFIX = "flinkx-core";
    public static final String CHUNJUN_CORE_JAR_PREFIX = "chunjun-core";

    /** 插件加载方式键，需同时下发给 chunjun 以保持 worker 与集群端一致 */
    public static final String FLINKX_PLUGIN_LOAD_MODE = "pluginLoadMode";

    /** 插件走 classpath，依赖集群端已预置插件目录 */
    public static final String FLINK_PLUGIN_CLASSPATH_LOAD = "classpath";
    /** 插件随作业上传，避免集群端缺少插件目录 */
    public static final String FLINK_PLUGIN_SHIPFILE_LOAD = "shipfile";

    // ------------------------------------------------------------------------
    // Kerberos Configs
    // ------------------------------------------------------------------------

    /** 是否开启 Kerberos 认证，开启后所有集群交互需先登录 */
    public static final String OPEN_KERBEROS_KEY = "openKerberos";
    public static final String ZOOKEEPER_CLIENT_APPEND_JAAS_ENABLE= "zookeeper.client.append.jaas.enable";

    // ------------------------------------------------------------------------
    // Restful Url Format Configs
    // ------------------------------------------------------------------------

    /** REST 请求最大重试次数，规避网络抖动导致的误判 */
    public static final int HTTP_MAX_RETRY = 3;
    /** Yarn REST 的认证 token 配置键 */
    public static final String HTTP_AUTHENTICATION_TOKEN_KEY = "http.authentication.token";
    public static final String TASKMANAGERS_URL_FORMAT = "%s/taskmanagers";
    public static final String JOBMANAGER_LOG_URL_FORMAT = "%s/jobmanager/log";
    public static final String JOB_EXCEPTIONS_URL_FORMAT = "/jobs/%s/exceptions";
    public final static String JOB_ACCUMULATOR_URL_FORMAT = "/jobs/%s/accumulators";
    public static final String JOB_URL_FORMAT = "/jobs/%s";
    public static final String JOB_CHECKPOINTS_URL_FORMAT = "/jobs/%s/checkpoints";
    public static final String TASKMANAGERS_KEY = "taskmanagers";

    public static final String YARN_APPLICATION_URL_FORMAT = "%s/ws/v1/cluster/apps/%s";
    public static final String YARN_CONTAINER_LOG_URL_FORMAT = "%s/node/containerlogs/%s/%s";

    // ------------------------------------------------------------------------
    // checkpoint clean Configs
    // ------------------------------------------------------------------------

    /** checkpoint 保留时长配置键 */
    public static final String CHECKPOINT_RETAIN_TIME = "checkpoint.retain.time";
    /** 默认保留 7 天，兼顾存储成本与故障恢复窗口 */
    public static final int DEFAULT_CHECKPOINT_RETAIN_TIME = 604800;

    // ------------------------------------------------------------------------
    // jar file Configs
    // ------------------------------------------------------------------------

    /** hdfs 协议前缀，用于判断插件包是否已上传到 hdfs */
    public static final String PREFIX_HDFS = "hdfs://";

    public static final String REMOTE_FLINK_LIB_DIR = "remoteFlinkLibDir";
    public static final String REMOTE_CHUNJUN_DIST_DIR = "remoteChunjunDistDir";
    public static final String FLINK_LIB_DIR = "flinkLibDir";
    public static final String CHUNJUN_DIST_DIR = "chunjunDistDir";
}
