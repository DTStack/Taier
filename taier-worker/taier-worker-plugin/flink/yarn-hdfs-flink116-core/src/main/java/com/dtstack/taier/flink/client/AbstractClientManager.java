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

package com.dtstack.taier.flink.client;


import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.flink.base.enums.ClusterMode;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.config.HadoopConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.pluginapi.CustomThreadFactory;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.pluginapi.util.RetryUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.flink.client.program.ClusterClient;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.yarn.YarnClusterClientFactory;
import org.apache.flink.yarn.YarnClusterDescriptor;
import org.apache.flink.yarn.configuration.YarnConfigOptions;
import org.apache.hadoop.fs.Path;
import org.apache.hadoop.yarn.client.api.YarnClient;
import org.apache.hadoop.yarn.conf.YarnConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 客户端管理器骨架，集中持有 Flink/Hadoop 配置与 YarnClient，
 * 把各集群模式差异留给 PerJob/Session/Standalone 子类实现
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class AbstractClientManager implements IClientManager {

    private static final Logger LOG = LoggerFactory.getLogger(AbstractClientManager.class);

    /**
     * original properties from console
     */
    private Properties flinkExtProp;

    /**
     * dtstack-defined configuration
     */
    protected FlinkConfig flinkConfig;

    /**
     * flink-defined configuration
     */
    protected Configuration flinkConfiguration;

    /** hadoop 与 yarn 的客户端配置，Kerberos、队列、默认 fs 等信息都从这里取 */
    protected HadoopConfig hadoopConfig;

    /** 共享的 YarnClient，standalone 模式下不创建；用 volatile 保证懒加载时的可见性 */
    private volatile YarnClient yarnClient;

    /** 专用于异步探测 YarnClient 可用性的线程池，避免 Kerberos 场景下主线程 hang 死 */
    private final ThreadPoolExecutor threadPoolExecutor;

    public AbstractClientManager(FlinkConfig flinkConfig, HadoopConfig hadoopConf) {
        this.hadoopConfig = hadoopConf;
        this.flinkConfig = flinkConfig;
        flinkConfiguration = new Configuration();
        if (!ClusterMode.STANDALONE.name().equalsIgnoreCase(flinkConfig.getClusterMode())) {
            this.yarnClient = buildYarnClient();
        }
        this.threadPoolExecutor = new ThreadPoolExecutor(this.flinkConfig.getAsyncCheckYarnClientThreadNum(), this.flinkConfig.getAsyncCheckYarnClientThreadNum(),
                0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), new CustomThreadFactory("flink_yarnclient"));
    }

    /** 不同集群模式获取 ClusterClient 的方式完全不同，强制子类实现 */
    @Override
    public ClusterClient getClusterClient(JobIdentifier jobIdentifier) {
        throw new PluginDefineException("subClass must override getClusterClient method");
    }

    /**
     * SecurityUtils.login 的地方才可以直接调用此方法，否则使用 buildYarnClient
     */
    @Override
    public YarnClient getYarnClient(){
        long startTime = System.currentTimeMillis();
        try {
            // 双重检查保证只初始化一次，避免多线程提交时重复创建连接
            if (yarnClient == null) {
                synchronized (this) {
                    if (yarnClient == null) {
                        LOG.info("build Yarn Client!");
                        YarnClient tempYarnClient = YarnClient.createYarnClient();
                        tempYarnClient.init(hadoopConfig.getYarnConfiguration());
                        tempYarnClient.start();
                        yarnClient = tempYarnClient;
                    }
                }
            } else {
                // 异步超时判断下是否可用，kerberos 开启下会出现hang死情况
                // 用 getAllQueues 做心跳探测，超时或异常会进入下方兜底逻辑重建客户端
                RetryUtil.asyncExecuteWithRetry(() -> yarnClient.getAllQueues(),
                        1,
                        0,
                        false,
                        30000L,
                        threadPoolExecutor);
            }
        } catch (Throwable e) {
            // 探测失败说明旧客户端已不可用，直接重建而非继续返回失效实例
            LOG.error("build YarnClient failed![backup]", e);
            YarnClient tempYarnClient = YarnClient.createYarnClient();
            tempYarnClient.init(hadoopConfig.getYarnConfiguration());
            tempYarnClient.start();
            yarnClient = tempYarnClient;
        } finally {
            if (LOG.isDebugEnabled()) {
                long endTime= System.currentTimeMillis();
                LOG.debug("cost getYarnClient start-time:{} end-time:{}, cost:{}.", startTime, endTime, endTime - startTime);
            }
        }
        return yarnClient;
    }

    /**
     * 创建YarnClient 增加 KerberosUtils 逻辑
     */
    private YarnClient buildYarnClient() {
        try {
            return KerberosUtils.login(flinkConfig, () -> {
                LOG.info("buildYarnClient, init YarnClient!");
                YarnClient tempYarnClient = YarnClient.createYarnClient();
                tempYarnClient.init(hadoopConfig.getYarnConfiguration());
                tempYarnClient.start();
                return tempYarnClient;
            }, hadoopConfig.getYarnConfiguration());
        } catch (Exception e) {
            LOG.error("buildYarnClient initSecurity happens error", e);
            throw new PluginDefineException(e);
        }
    }

    public FlinkConfig getFlinkConfig() {
        return flinkConfig;
    }

    public void setFlinkConfig(FlinkConfig flinkConfig) {
        this.flinkConfig = flinkConfig;
    }

    /** 提交时会在此基础上做深拷贝再按任务维度覆盖，避免影响全局配置 */
    public Configuration getFlinkConfiguration() {
        return flinkConfiguration;
    }

    /** 合并构建器产出的全局配置，子类构造期调用一次即可 */
    public void addFlinkConfiguration(Configuration flinkGlobalConfiguration) {
        this.flinkConfiguration.addAll(flinkGlobalConfiguration);
    }

    public HadoopConfig getHadoopConfig() {
        return hadoopConfig;
    }

    public void setHadoopConfig(HadoopConfig hadoopConfig) {
        this.hadoopConfig = hadoopConfig;
    }

    /**
     * 从flink lib中找到dist jar
     */
    public List<URL> getFlinkJarFile(String flinkJarPath, YarnClusterDescriptor clusterDescriptor) throws MalformedURLException {
        List<URL> classPaths = new ArrayList<>();
        if (flinkJarPath != null) {
            File flinkDir = new File(flinkJarPath);
            if(flinkDir.exists() && flinkDir.isDirectory()){
                File[] jars = flinkDir.listFiles();
                if(null == jars){
                    throw new PluginDefineException("could not find any jar file from lib dir");
                }
                for (File file : jars) {
                    // dist 包必须作为自身的启动 jar，其余 lib 作为用户 classpath 上传
                    if (file.toURI().toURL().toString().contains("flink-dist")) {
                        clusterDescriptor.setLocalJarPath(new Path(file.toURI().toURL().toString()));
                    } else {
                        classPaths.add(file.toURI().toURL());
                    }
                }
            }

        } else {
            throw new PluginDefineException("The Flink jar path is null");
        }
        return classPaths;
    }

    /** 统一补上队列信息后创建 Yarn 集群描述符，保证所有提交路径的队列口径一致 */
    public YarnClusterDescriptor getClusterDescriptor(Configuration configuration, YarnConfiguration yarnConfiguration) {
        // add yarn queue configure
        configuration.setString(YarnConfigOptions.APPLICATION_QUEUE.key(), flinkConfig.getQueue());

        YarnClusterClientFactory clusterClientFactory = new YarnClusterClientFactory();

        // 复制一份 yarn 配置再交给工厂，避免工厂内部修改污染共享的 hadoop 配置对象
        YarnConfiguration newYarnConfig = new YarnConfiguration();
        for (Map.Entry<String, String> next : yarnConfiguration) {
            newYarnConfig.set(next.getKey(), next.getValue());
        }
        return clusterClientFactory.createClusterDescriptor(configuration, newYarnConfig);
    }

    /**
     * 插件包及Lib包提前上传至HDFS，设置远程HDFS路径参数
     * {@link com.dtstack.taier.flink.config.FlinkConfig}
     */
    public Configuration setHdfsFlinkJarPath(FlinkConfig flinkConfig, Configuration flinkConfiguration){
        //检查HDFS上是否已经上传插件包及Lib包
        String remoteFlinkLibDir = flinkConfig.getRemoteFlinkLibDir();
        //remotePluginRootDir默认不为空
        String remoteChunjunDistDir = flinkConfig.getRemoteChunjunDistDir();
        //不考虑二者只有其一上传到了hdfs上的情况
        if(StringUtils.startsWith(remoteFlinkLibDir, ConfigConstant.PREFIX_HDFS) && StringUtils.startsWith(remoteChunjunDistDir, ConfigConstant.PREFIX_HDFS)){
            flinkConfiguration.setString(ConfigConstant.REMOTE_FLINK_LIB_DIR, remoteFlinkLibDir);
            flinkConfiguration.setString(ConfigConstant.REMOTE_CHUNJUN_DIST_DIR, remoteChunjunDistDir);
            flinkConfiguration.setString(ConfigConstant.FLINK_LIB_DIR, flinkConfig.getFlinkLibDir());
            flinkConfiguration.setString(ConfigConstant.CHUNJUN_DIST_DIR, flinkConfig.getChunjunDistDir());
        }
        return flinkConfiguration;
    }
}
