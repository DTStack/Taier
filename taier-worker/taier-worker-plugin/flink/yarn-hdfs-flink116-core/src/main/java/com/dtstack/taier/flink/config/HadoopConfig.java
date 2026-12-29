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

import com.dtstack.taier.base.util.HadoopConfTool;
import org.apache.commons.collections.MapUtils;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.CommonConfigurationKeys;
import org.apache.hadoop.yarn.conf.YarnConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * 把控制台下发的 core-site/yarn-site 配置转换成 Hadoop 客户端对象，
 * 使 worker 不依赖本地 hadoop 配置文件
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class HadoopConfig {

    private static final Logger LOG = LoggerFactory.getLogger(HadoopConfig.class);

    /** core-site 配置，同时作为 yarn 配置的基底 */
    private Configuration coreConfiguration;
    /** yarn-site 配置，继承 core 配置后叠加 yarn 相关项 */
	private YarnConfiguration yarnConfiguration;

	private HadoopConfig(){}

    public HadoopConfig(Map<String, Object> coreConf, Map<String, Object> yarnConf){
        initCoreConfig(coreConf);
        initYarnConfig(yarnConf);
    }

    /** 逐项写入 core 配置；仅处理字符串与布尔，其余类型暂不支持自动转换 */
    private void initCoreConfig(Map<String, Object> conf){

        // false 表示不加载本地 core-site.xml，以控制台下发的配置为唯一来源
        coreConfiguration = new Configuration(false);
        // 关闭 hdfs 实现类缓存，避免 worker 内多次切换集群时复用错误的 FileSystem 实现
        HadoopConfTool.setFsHdfsImplDisableCache(coreConfiguration);
        // todo: support all type conversion
        if(MapUtils.isNotEmpty(conf)){
            conf.keySet().forEach(key ->{
                Object value = conf.get(key);
                if (value instanceof String){
                    coreConfiguration.set(key, (String) value);
                } else if (value instanceof Boolean){
                    coreConfiguration.setBoolean(key, (boolean) value);
                }
            });
            conf.put(CommonConfigurationKeys.IPC_CLIENT_FALLBACK_TO_SIMPLE_AUTH_ALLOWED_KEY, true);
        }

        // 允许在非安全集群上回退到 simple 认证，避免 kerberos 配置残留导致连接被拒
        coreConfiguration.setBoolean(CommonConfigurationKeys.IPC_CLIENT_FALLBACK_TO_SIMPLE_AUTH_ALLOWED_KEY, true);
    }

    /** 在 core 配置基础上叠加 yarn 配置，并补齐 yarn 默认端口等缺省项 */
    private void initYarnConfig(Map<String, Object> conf){

        // yarn 配置继承 core 配置，保证 fs.defaultFS 等基础项在 yarn 侧同样可见
        yarnConfiguration = new YarnConfiguration(coreConfiguration);
        // todo: support all type conversion
        if(MapUtils.isNotEmpty(conf)){
            conf.keySet().forEach(key ->{
                Object value = conf.get(key);
                if (value instanceof String){
                    yarnConfiguration.set(key, (String) value);
                } else if (value instanceof Boolean){
                    yarnConfiguration.setBoolean(key, (boolean) value);
                }
            });
            conf.put(CommonConfigurationKeys.IPC_CLIENT_FALLBACK_TO_SIMPLE_AUTH_ALLOWED_KEY, true);
        }

        // 补齐用户未配置的 yarn 默认项（如 RM 地址、端口），否则 yarn 客户端无法建连
        HadoopConfTool.setDefaultYarnConf(yarnConfiguration, conf);
    }

    public Configuration getCoreConfiguration(){
        return coreConfiguration;
    }

    /** 供需要拼接 hdfs 路径的场景直接取默认文件系统地址 */
    public String getDefaultFs(){
        return coreConfiguration.get("fs.defaultFS");
    }

    public YarnConfiguration getYarnConfiguration() {
        return yarnConfiguration;
    }

}
