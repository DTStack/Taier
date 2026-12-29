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


package com.dtstack.taier.flink.config;

import com.dtstack.taier.base.BaseConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.google.common.base.Strings;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 插件全部可配项的载体，字段名即控制台下发的参数名；
 * 参数说明见 https://dtstack.yuque.com/rd-center/sm6war/mqef0g，
 * 使用方为 {@link com.dtstack.taier.flink.client.AbstractClientManager} 与 {@link com.dtstack.taier.flink.config.PluginConfig}
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class FlinkConfig extends BaseConfig {

    /** 引擎侧配置项名集合，透传插件参数时需过滤掉这些键，避免重复设置 */
    private static List<String> ENGINE_FLINK_CONFIGS= initEngineFlinkConfigFields();

    /** chunjun dist jar directory*/
    private String chunjunDistDir;

    /** remote chunjun dist jar directory*/
    private String remoteChunjunDistDir;

    /** flink lib jar directory*/
    private String flinkLibDir;

    /** remote flink lib jar directory*/
    private String remoteFlinkLibDir;

    /** 集群类型标识，用于区分同一引擎下的不同集群实例 */
    private String typeName;

    /** 外部可访问的 JobManager 地址，standalone 等无法从 yarn 获取地址时使用 */
    private String flinkJobMgrUrl;

    /** 部署模式：perjob/session/standalone，决定使用哪个 ClientManager */
    private String clusterMode;

    /** 集群名，参与 session 应用名拼接，保证同一 yarn 队列下不同集群的 session 互不干扰 */
    private String cluster;

    /** yarn 队列名，提交与资源校验都以该队列为准 */
    private String queue;

    /** core-site 配置项，避免依赖 worker 本地 hadoop 配置文件 */
    private Map<String, Object> hadoopConf;

    /** yarn-site 配置项，同上 */
    private Map<String, Object> yarnConf;

    /** 是否允许弹性伸缩容量，空值视为允许 */
    private String elasticCapacity;

    /** yarn 队列可接受的待提交任务数，用于提交前资源排队判断 */
    private String yarnAccepterTaskNumber;

    /** 异步探测 YarnClient 可用性的线程数，Kerberos 场景下避免探测阻塞影响提交 */
    private int asyncCheckYarnClientThreadNum = 3;

    /** Kerberos 认证参数（principal、keytab 等） */
    private Map<String, String> kerberosConfig;

    /** session 应用名前缀，需与手工启动的 session 名保持一致才能被识别 */
    private String flinkSessionName = "Flink_session";

    public static final String DEFAULT_QUEUE = "default";

    /** session 不健康时的最大重试次数，超过后由 leader 降低重试频率 */
    private int sessionRetryNum = 5;

    /** session start by engine*/
    private boolean sessionStartAuto = false;

    /** 是否开启 Flink HA，开启后使用 zookeeper 保存恢复元数据 */
    private boolean flinkHighAvailability = false;


    /** 插件加载方式：shipfile 随作业上传（默认，集群端无需预置插件）；classpath 复用集群已预置的插件目录 */
    private String pluginLoadMode = "shipfile";


    /** 每隔多少次提交做一次 session 健康检查（提交探测作业） */
    private int checkSubmitJobGraphInterval = 60;

    /** 选主等待时间，避免多 worker 同时争抢 leader 造成 session 重复拉起 */
    private int monitorElectionWaitTime = 5 * 1000;

    /** 提交任务等待超时，单位分钟 */
    private long submitTimeout = 5;

    /** zookeeper 连接超时，HA 与选主使用 */
    private int zkConnectionTimeout = 5000;

    /** zookeeper 会话超时，HA 与选主使用 */
    private int zkSessionTimeout = 5000;

    public int getZkConnectionTimeout() {
        return zkConnectionTimeout;
    }

    public void setZkConnectionTimeout(int zkConnectionTimeout) {
        this.zkConnectionTimeout = zkConnectionTimeout;
    }

    public int getZkSessionTimeout() {
        return zkSessionTimeout;
    }

    public void setZkSessionTimeout(int zkSessionTimeout) {
        this.zkSessionTimeout = zkSessionTimeout;
    }

    public int getAsyncCheckYarnClientThreadNum() {
        return asyncCheckYarnClientThreadNum;
    }

    public void setAsyncCheckYarnClientThreadNum(int asyncCheckYarnClientThreadNum) {
        this.asyncCheckYarnClientThreadNum = asyncCheckYarnClientThreadNum;
    }

    /** session 健康探测 jar 的存放目录，未配置时取插件内置默认路径 */
    private String sessionCheckJarPath;

    /** 未配置时回退到内置默认路径，保证健康检查能力开箱可用 */
    public String getSessionCheckJarPath() {
        if(Strings.isNullOrEmpty(sessionCheckJarPath)){
            return ConfigConstant.DEFAULT_SESSION_CHECK_PATH;
        }
        return sessionCheckJarPath;
    }

    public void setSessionCheckJarPath(String sessionCheckJarPath) {
        this.sessionCheckJarPath = sessionCheckJarPath;
    }


    public int getSessionRetryNum() {
        return sessionRetryNum;
    }

    public void setSessionRetryNum(int sessionRetryNum) {
        this.sessionRetryNum = sessionRetryNum;
    }

    /** 是否监控处于 ACCEPTED 的应用，用于等待资源阶段提前感知提交失败 */
    private boolean monitorAcceptedApp = false;

    public boolean getMonitorAcceptedApp() {
        return monitorAcceptedApp;
    }

    public void setMonitorAcceptedApp(boolean monitorAcceptedApp) {
        this.monitorAcceptedApp = monitorAcceptedApp;
    }

    public int getMonitorElectionWaitTime() {
        return monitorElectionWaitTime;
    }

    public void setMonitorElectionWaitTime(int monitorElectionWaitTime) {
        this.monitorElectionWaitTime = monitorElectionWaitTime;
    }

    public String getTypeName() {
        return typeName;
    }

    public void setTypeName(String typeName) {
        this.typeName = typeName;
    }

    public String getFlinkJobMgrUrl() {
        return flinkJobMgrUrl;
    }

    public void setFlinkJobMgrUrl(String flinkJobMgrUrl) {
        this.flinkJobMgrUrl = flinkJobMgrUrl;
    }

    public String getClusterMode() {
        return clusterMode;
    }

    public void setClusterMode(String clusterMode) {
        this.clusterMode = clusterMode;
    }

    public Map<String, Object> getHadoopConf() {
        return hadoopConf;
    }

    public void setHadoopConf(Map<String, Object> hadoopConf) {
        this.hadoopConf = hadoopConf;
    }

    public Map<String, Object> getYarnConf() {
        return yarnConf;
    }

    public void setYarnConf(Map<String, Object> yarnConf) {
        this.yarnConf = yarnConf;
    }

    public String getFlinkLibDir() {
        return flinkLibDir;
    }

    public void setFlinkLibDir(String flinkLibDir) {
        this.flinkLibDir = flinkLibDir;
    }

    public void setElasticCapacity(String elasticCapacity) {
        this.elasticCapacity = elasticCapacity;
    }

    public void setYarnAccepterTaskNumber(String yarnAccepterTaskNumber) {
        this.yarnAccepterTaskNumber = yarnAccepterTaskNumber;
    }

    public Map<String, String> getKerberosConfig() {
        return kerberosConfig;
    }

    public void setKerberosConfig(Map<String, String> kerberosConfig) {
        this.kerberosConfig = kerberosConfig;
    }

    public String getFlinkSessionName() {
        return flinkSessionName;
    }

    public void setFlinkSessionName(String flinkSessionName) {
        this.flinkSessionName = flinkSessionName;
    }

    public boolean getSessionStartAuto() {
        return sessionStartAuto;
    }

    public void setSessionStartAuto(boolean sessionStartAuto) {
        this.sessionStartAuto = sessionStartAuto;
    }

    public boolean getFlinkHighAvailability() {
        return flinkHighAvailability;
    }

    public void setFlinkHighAvailability(boolean flinkHighAvailability) {
        this.flinkHighAvailability = flinkHighAvailability;
    }

    /** 默认 shipfile，即插件包随作业一起上传，避免集群端缺少插件目录 */
    public String getPluginLoadMode() {
        if (Strings.isNullOrEmpty(pluginLoadMode)) {
            return ConfigConstant.FLINK_PLUGIN_SHIPFILE_LOAD;
        }
        return pluginLoadMode;
    }

    public void setPluginLoadMode(String pluginLoadMode) {
        this.pluginLoadMode = pluginLoadMode;
    }


    /** 集群名缺失时回退到默认队列名，保证 session 应用名始终可拼接 */
    public String getCluster() {
        return StringUtils.isBlank(cluster) ? DEFAULT_QUEUE : cluster;
    }

    public void setCluster(String cluster) {
        this.cluster = cluster;
    }

    /** 未显式配置时视为允许弹性容量，保持与历史行为一致 */
    public boolean getElasticCapacity() {
        return StringUtils.isBlank(elasticCapacity) || Boolean.parseBoolean(elasticCapacity);
    }

    /** 队列可接受任务数，未配置时按 1 处理（配置非法则取 2，兼容历史取值） */
    public int getYarnAccepterTaskNumber() {
        return StringUtils.isBlank(yarnAccepterTaskNumber) ? 1: NumberUtils.toInt(yarnAccepterTaskNumber,2);
    }

    public static List<String> getEngineFlinkConfigs() {
        return ENGINE_FLINK_CONFIGS;
    }

    public static void setEngineFlinkConfigs(List<String> engineFlinkConfigs) {
        ENGINE_FLINK_CONFIGS = engineFlinkConfigs;
    }

    public int getCheckSubmitJobGraphInterval() {
        return checkSubmitJobGraphInterval;
    }

    public void setCheckSubmitJobGraphInterval(int checkSubmitJobGraphInterval) {
        this.checkSubmitJobGraphInterval = checkSubmitJobGraphInterval;
    }

    /** 反射收集本类及父类的非静态字段名，作为“引擎自有配置”的判定依据，避免新增字段时漏维护 */
    private static List<String> initEngineFlinkConfigFields() {
        Class<BaseConfig> baseClazz = BaseConfig.class;
        Field[] baseConfigFields = baseClazz.getDeclaredFields();

        Class<FlinkConfig> FlinkConfigClazz = FlinkConfig.class;
        Field[] flinkConfigFields = FlinkConfigClazz.getDeclaredFields();

        Field[] fields = ArrayUtils.addAll(flinkConfigFields, baseConfigFields);
        List<String> engineFlinkConfigs = new ArrayList<>(fields.length);
        for (Field field : fields) {
            // 跳过静态常量，只保留真正的可配字段名
            if ((field.getModifiers() & java.lang.reflect.Modifier.STATIC) != java.lang.reflect.Modifier.STATIC) {
                String name = field.getName();
                engineFlinkConfigs.add(name);
            }
        }
        return engineFlinkConfigs;
    }

    public long getSubmitTimeout() {
        return submitTimeout;
    }

    public void setSubmitTimeout(long submitTimeout) {
        this.submitTimeout = submitTimeout;
    }

    public String getRemoteFlinkLibDir() {
        return remoteFlinkLibDir;
    }

    public void setRemoteFlinkLibDir(String remoteFlinkLibDir) {
        this.remoteFlinkLibDir = remoteFlinkLibDir;
    }

    public String getChunjunDistDir() {
        return chunjunDistDir;
    }

    public void setChunjunDistDir(String chunjunDistDir) {
        this.chunjunDistDir = chunjunDistDir;
    }

    public String getRemoteChunjunDistDir() {
        return remoteChunjunDistDir;
    }

    public void setRemoteChunjunDistDir(String remoteChunjunDistDir) {
        this.remoteChunjunDistDir = remoteChunjunDistDir;
    }

    public String getQueue() {
        return queue;
    }

    public void setQueue(String queue) {
        this.queue = queue;
    }
}
