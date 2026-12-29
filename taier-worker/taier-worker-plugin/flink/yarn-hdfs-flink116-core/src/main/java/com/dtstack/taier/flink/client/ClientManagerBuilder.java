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

import com.dtstack.taier.base.util.HadoopConfTool;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.flink.base.enums.ClusterMode;
import com.dtstack.taier.flink.perjob.client.PerJobClientManager;
import com.dtstack.taier.flink.session.client.SessionClientManager;
import com.dtstack.taier.flink.standalone.client.StandaloneClientManager;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.config.HadoopConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import org.apache.commons.lang3.StringUtils;
import org.apache.flink.configuration.Configuration;

import java.util.Properties;

/**
 * 按集群模式构建对应的客户端管理器，并为其准备公共的全局配置
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class ClientManagerBuilder {

    private FlinkConfig flinkConfig;

    /** 由 hadoopConf/yarnConf 解析而来，供各管理器创建 Yarn 客户端使用 */
    private HadoopConfig hadoopConfig;

    private Properties flinkExtProp;

    /**
     * perJob and session mode need to add additional config
     */
    private Configuration flinkGlobalConfiguration;

    private ClientManagerBuilder() {
    }

    /** 入口方法：先解析 hadoop 配置，再生成各模式共用的基础配置 */
    public static ClientManagerBuilder newInstance(FlinkConfig flinkConfig, Properties flinkExtProp) {
        HadoopConfig hadoopConfig = new HadoopConfig(
                flinkConfig.getHadoopConf(),
                flinkConfig.getYarnConf()
        );
        ClientManagerBuilder clientManagerBuilder = new ClientManagerBuilder();
        clientManagerBuilder.setFlinkConfig(flinkConfig);
        clientManagerBuilder.setHadoopConfig(hadoopConfig);
        clientManagerBuilder.setFlinkExtProp(flinkExtProp);
        clientManagerBuilder.createFlinkGlobalConfiguration();
        return clientManagerBuilder;
    }

    /** 只有 yarn 相关模式需要把 hadoop 配置序列化进 flink 配置，standalone 直接追加即可 */
    public AbstractClientManager build() {
        AbstractClientManager clientManager;
        ClusterMode clusterMode = ClusterMode.getClusteMode(flinkConfig.getClusterMode());
        switch (clusterMode) {
            case PER_JOB:
                fillFlinkConfWithHadoopConf(flinkGlobalConfiguration, hadoopConfig);
                clientManager = new PerJobClientManager(flinkConfig, hadoopConfig, flinkGlobalConfiguration);
                break;
            case SESSION:
                fillFlinkConfWithHadoopConf(flinkGlobalConfiguration, hadoopConfig);
                clientManager = new SessionClientManager(flinkConfig, hadoopConfig, flinkGlobalConfiguration);
                break;
            case STANDALONE:
                // standalone 无需 yarn 配置，构造后再合并全局配置
                clientManager = new StandaloneClientManager(flinkConfig, hadoopConfig);
                clientManager.addFlinkConfiguration(flinkGlobalConfiguration);
                break;
            default:
                throw new PluginDefineException("not support clusterMode: " + clusterMode);
        }
        return clientManager;
    }


    /** 生成各集群模式共用的基础配置：akka 超时、kerberos 开关，并透传控制台参数 */
    public void createFlinkGlobalConfiguration() {

        Configuration config = new Configuration();
        config.setString(ConfigConstant.AKKA_CLIENT_TIMEOUT.key(),
                ConfigConstant.AKKA_CLIENT_TIMEOUT.defaultValue());
        config.setString(ConfigConstant.AKKA_ASK_TIMEOUT.key(),
                ConfigConstant.AKKA_ASK_TIMEOUT.defaultValue());
        config.setString(ConfigConstant.AKKA_TCP_TIMEOUT.key(),
                ConfigConstant.AKKA_TCP_TIMEOUT.defaultValue());
        config.setBoolean(ConfigConstant.OPEN_KERBEROS_KEY, flinkConfig.isOpenKerberos());

        // 把控制台参数透传为 Flink 配置，但插件自身字段不能下发，否则会被引擎误当作 flink 配置项
        if (flinkExtProp != null) {
            for (Object key : flinkExtProp.keySet()) {
                String newKey = (String) key;
                String value = flinkExtProp.getProperty(newKey);
                if (StringUtils.isEmpty(value) || FlinkConfig.getEngineFlinkConfigs().contains(key.toString())) {
                    continue;
                }
                config.setString(newKey, value);
            }
        }
        flinkGlobalConfiguration = config;
    }

    /** 把 hadoop/yarn 配置序列化后随作业下发，使集群端无需依赖本地配置文件 */
    public void fillFlinkConfWithHadoopConf(Configuration flinkConfiguration, HadoopConfig hadoopConf) {
        if (hadoopConf == null) {
            return;
        }
        flinkConfiguration.setBytes(ConfigConstant.HADOOP_CONF_BYTES_KEY, HadoopConfTool.serializeHadoopConf(hadoopConf.getCoreConfiguration()));
        flinkConfiguration.setBytes(ConfigConstant.YARN_CONF_BYTES_KEY, HadoopConfTool.serializeHadoopConf(hadoopConf.getYarnConfiguration()));
    }

    public void setFlinkConfig(FlinkConfig flinkConfig) {
        this.flinkConfig = flinkConfig;
    }

    public void setHadoopConfig(HadoopConfig hadoopConfig) {
        this.hadoopConfig = hadoopConfig;
    }

    public void setFlinkExtProp(Properties flinkExtProp) {
        this.flinkExtProp = flinkExtProp;
    }
}
