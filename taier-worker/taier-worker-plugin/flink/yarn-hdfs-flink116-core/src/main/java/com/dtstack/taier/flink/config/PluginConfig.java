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

import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.pluginapi.JarFileInfo;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.enums.EDeployMode;
import com.dtstack.taier.pluginapi.enums.EJobType;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.pluginapi.util.PublicUtil;
import com.google.common.base.Charsets;
import com.google.common.collect.Lists;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.List;

/**
 * 收敛 chunjun 核心包位置与插件加载方式，负责定位核心 jar 并拼装提交参数
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class PluginConfig {

    private static final Logger LOG = LoggerFactory.getLogger(PluginConfig.class);

    /** chunjun 插件包在 hdfs 上的目录，shipfile 模式下集群端据此加载连接器 */
    private String remoteChunjunDistDir;

    /** chunjun 核心包及插件的本地目录，提交时需要从中定位核心 jar */
    private String chunjunDistDir;

    /**
     * 插件上传方式
     */
    private String pluginLoadMode;

    private PluginConfig() {
    }

    /** 由插件配置派生，构造即完成初始化 */
    public static PluginConfig newInstance(FlinkConfig flinkConfig) {
        PluginConfig pluginConfig = new PluginConfig();
        pluginConfig.init(flinkConfig);
        return pluginConfig;
    }

    /** 只摘取提交期需要的三项配置，避免持有整份插件配置 */
    public void init(FlinkConfig flinkConfig) {
        this.pluginLoadMode = flinkConfig.getPluginLoadMode();
        this.chunjunDistDir = flinkConfig.getChunjunDistDir();
        this.remoteChunjunDistDir = flinkConfig.getRemoteChunjunDistDir();
        LOG.info("---------chunjun local plugin dir is: " + chunjunDistDir);
        LOG.info("---------chunjun remote plugin dir is: " + remoteChunjunDistDir);
    }

    /** 对外提供核心 jar 信息；每次实时定位而不缓存，保证插件目录更新后能立即生效 */
    public JarFileInfo getCoreJarInfo() {
        JarFileInfo jarFileInfo = new JarFileInfo();
        String coreJarPath = getCoreJarPath();
        jarFileInfo.setJarPath(coreJarPath);
        return jarFileInfo;
    }

    /** 在插件目录中按前缀定位 chunjun 核心 jar，找不到直接抛错，避免带着空 jar 路径提交到集群 */
    private String getCoreJarPath() {
        File pluginDir = new File(chunjunDistDir);
        if (pluginDir.exists() && pluginDir.isDirectory()) {
            // 同时兼容 flinkx-core 与 chunjun-core 两种历史命名；转小写匹配以忽略大小写差异
            File[] jarFiles = pluginDir.listFiles((dir, name)
                    -> (name.toLowerCase().startsWith(ConfigConstant.FLINKX_CORE_JAR_PREFIX)
                    || name.toLowerCase().startsWith(ConfigConstant.CHUNJUN_CORE_JAR_PREFIX))
                    && name.toLowerCase().endsWith(".jar"));

            // 目录中存在多个版本时按文件名任意取第一个，暂不做版本仲裁
            if (jarFiles != null && jarFiles.length > 0) {
                return jarFiles[0].getAbsolutePath();
            }
        }
        throw new PluginDefineException("Can not find chunjun core jar in path: " + chunjunDistDir);
    }

    /** 把任务信息拼装成 chunjun Main 的启动参数（mode/job/jobType/插件目录/confProp），供三条提交路径共用 */
    public List<String> buildProgramArgs(JobClient jobClient) throws IOException {
        String args = jobClient.getClassArgs();
        List<String> programArgs = Lists.newArrayList();
        if (StringUtils.isNotBlank(args)) {
            // 按空格,制表符等进行拆分
            programArgs.addAll(Arrays.asList(args.split("\\s+")));
        }

        programArgs.add("-mode");
        // 默认情况，以yarn-per-job模式构建jobGraph
        if (EDeployMode.SESSION.getType().equals(jobClient.getDeployMode())) {
            programArgs.add("yarn-session");
        } else if (EDeployMode.STANDALONE.getType().equals(jobClient.getDeployMode())) {
            programArgs.add("standalone");
        } else {
            programArgs.add("yarn-per-job");
        }

        String jobType;
        EJobType jobTypeEnum = jobClient.getJobType();
        if (EJobType.SQL.equals(jobTypeEnum)) {
            jobType = "sql";
            String jobContent = jobClient.getSql();
            programArgs.add("-job");
            programArgs.add(jobContent);
        } else if (EJobType.SYNC.equals(jobTypeEnum)) {
            jobType = "sync";
            // sync 任务的作业内容已在类参数里，这里只定位 -job 的位置
            int jobIndex = 0;
            for (; jobIndex < programArgs.size(); ++jobIndex) {
                if ("-job".equals(programArgs.get(jobIndex)) ||
                        "--job".equals(programArgs.get(jobIndex))) {
                    break;
                }
            }
            // 上游传递时做了 URL 编码，chunjun 需要原始 json，故在此解码回写
            String jobContent = java.net.URLDecoder.decode(programArgs.get(jobIndex + 1), "UTF-8");
            programArgs.set(jobIndex + 1, jobContent);
        } else {
            throw new UnsupportedOperationException("Unsupported EJobType: " + jobTypeEnum.name());
        }

        programArgs.add("-jobType");
        programArgs.add(jobType);

        programArgs.add("-jobName");
        programArgs.add(jobClient.getJobName());

        programArgs.add("-pluginLoadMode");
        programArgs.add(pluginLoadMode);

        programArgs.add("-chunjunDistDir");
        programArgs.add(chunjunDistDir);

        programArgs.add("-remoteChunJunDistDir");
        programArgs.add(remoteChunjunDistDir);

        // 任务级配置整体序列化后编码成一个参数，避免被空格切分成多个参数
        programArgs.add("-confProp");
        String confPropStr = PublicUtil.objToString(jobClient.getConfProperties());
        confPropStr = URLEncoder.encode(confPropStr, Charsets.UTF_8.name());
        programArgs.add(confPropStr);

        return programArgs;
    }

}
