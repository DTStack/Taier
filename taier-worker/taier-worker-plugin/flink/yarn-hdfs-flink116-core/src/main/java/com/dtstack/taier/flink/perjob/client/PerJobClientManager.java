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

package com.dtstack.taier.flink.perjob.client;

import com.dtstack.taier.base.enums.ClassLoaderType;
import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.flink.client.AbstractClientManager;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.config.HadoopConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.flink.util.FileUtil;
import com.dtstack.taier.flink.util.FlinkUtil;
import com.dtstack.taier.pluginapi.JarFileInfo;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.enums.ComputeType;
import com.dtstack.taier.pluginapi.enums.EJobType;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.pluginapi.pojo.ParamAction;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalListener;
import com.google.common.cache.RemovalNotification;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.flink.client.program.ClusterClient;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.CoreOptions;
import org.apache.flink.configuration.HighAvailabilityOptions;
import org.apache.flink.configuration.SecurityOptions;
import org.apache.flink.runtime.jobmanager.HighAvailabilityMode;
import org.apache.flink.yarn.Utils;
import org.apache.flink.yarn.YarnClusterDescriptor;
import org.apache.flink.yarn.configuration.YarnConfigOptions;
import org.apache.hadoop.yarn.api.records.ApplicationId;
import org.apache.hadoop.yarn.api.records.ApplicationReport;
import org.apache.hadoop.yarn.api.records.YarnApplicationState;
import org.apache.hadoop.yarn.client.api.YarnClient;
import org.apache.hadoop.yarn.util.ConverterUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * PerJob 模式的客户端管理：一个任务对应一个 Yarn 应用，
 * 负责按应用 id 缓存/检索 ClusterClient，并组装提交所需的集群描述符
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class PerJobClientManager extends AbstractClientManager {

    private static final Logger LOG = LoggerFactory.getLogger(PerJobClientManager.class);

    /**
     * used to cache ClusterClient of application.
     * ClusterClients are different when their pluginInfo are different.
     */
    private final Cache<String, ClusterClient> perJobClientCache = CacheBuilder.newBuilder()
            .removalListener(new ClusterClientRemovalListener())
            .expireAfterAccess(10, TimeUnit.MINUTES)
            .build();

    public PerJobClientManager(FlinkConfig flinkConfig, HadoopConfig hadoopConf, Configuration flinkGlobalConfiguration) {
        super(flinkConfig, hadoopConf);
        addFlinkConfiguration(flinkGlobalConfiguration);
    }

    /** 以 applicationId 为维度复用 ClusterClient；未命中时通过 descriptor 重新 retrieve，避免重复建连 */
    @Override
    public ClusterClient getClusterClient(JobIdentifier jobIdentifier) {
        String applicationId = jobIdentifier.getApplicationId();
        String taskId = jobIdentifier.getJobId();

        ClusterClient<ApplicationId> clusterClient;

        try {
            clusterClient = KerberosUtils.login(flinkConfig, () -> {
                try {

                    if (StringUtils.isBlank(applicationId)) {
                        throw new IllegalArgumentException("applicationId must not be empty! ");
                    }

                    // 缓存未命中时现场构造 descriptor 并 retrieve；缓存的 key 是 applicationId，
                    // 因为同一任务不同次提交对应不同应用，客户端不能混用
                    return perJobClientCache.get(applicationId, () -> {
                        // retrieve 只需要 descriptor，这里用最小化的 JobClient 让配置拼装逻辑可复用
                        ParamAction action = new ParamAction();
                        action.setJobId(taskId);
                        action.setName("taskId-" + taskId);
                        action.setTaskType(EJobType.SQL.getType());
                        action.setComputeType(ComputeType.STREAM.getType());
                        action.setTenantId(-1L);
                        // 通过 HA cluster-id 定位到目标应用，否则无法 retrieve 到正确实例
                        String taskParams = "high-availability.cluster-id=" + applicationId;
                        action.setTaskParams(taskParams);
                        JobClient jobClient = new JobClient(action);
                        try (YarnClusterDescriptor perJobYarnClusterDescriptor = createPerJobClusterDescriptor(jobClient)) {
                            return perJobYarnClusterDescriptor.retrieve(ConverterUtils.toApplicationId(applicationId)).getClusterClient();
                        }
                    });
                } catch (ExecutionException e) {
                    throw new PluginDefineException(e);
                }
            }, hadoopConfig.getYarnConfiguration());
        } catch (Exception e) {
            throw new PluginDefineException(e);
        }

        return clusterClient;
    }

    /** 组装 PerJob 提交所需的集群描述符：配置覆盖、hdfs 化插件包、安全文件与 classpath */
    public YarnClusterDescriptor createPerJobClusterDescriptor(JobClient jobClient) throws Exception {
        String flinkJarPath = flinkConfig.getFlinkLibDir();
        FileUtil.checkFileExist(flinkJarPath);

        Configuration newConf = applyToConfiguration(jobClient, new Configuration(flinkConfiguration));

        newConf = setHdfsFlinkJarPath(flinkConfig, newConf);

        // 资源收集会顺带把 keytab/krb5 写入配置，必须先于 descriptor 创建
        List<File> resourceFiles = getResourceFilesAndSetSecurityConfig(jobClient, newConf);

        YarnClusterDescriptor clusterDescriptor = getClusterDescriptor(newConf, hadoopConfig.getYarnConfiguration());
        List<URL> classPaths = getFlinkJarFile(flinkJarPath, clusterDescriptor);

        // 附加 jar 需进入用户 classpath，否则运行期加载不到用户代码
        if (CollectionUtils.isNotEmpty(jobClient.getAttachJarInfos())) {
            for (JarFileInfo jarFileInfo : jobClient.getAttachJarInfos()) {
                classPaths.add(new File(jarFileInfo.getJarPath()).toURI().toURL());
            }
        }

        if (CollectionUtils.isNotEmpty(resourceFiles)) {
            clusterDescriptor.addShipFiles(resourceFiles);
        }

        clusterDescriptor.setProvidedUserJarFiles(classPaths);
        return clusterDescriptor;
    }

    /** 用任务自身的配置覆盖全局配置，并补齐任务名、HA、加载模式等提交必需项 */
    private Configuration applyToConfiguration(JobClient jobClient, Configuration configuration) {
        Properties properties = jobClient.getConfProperties();
        if (properties != null) {
            for (Object key : properties.keySet()) {
                String keyStr = key.toString();
                // 只透传形如 a.b 的 flink 配置，过滤掉业务自定义的短键，防止污染引擎配置
                if (!StringUtils.contains(keyStr, ".")
                        && !StringUtils.equalsIgnoreCase(keyStr, ConfigConstant.LOG_LEVEL_KEY)) {
                    continue;
                }
                String value = properties.getProperty(keyStr);
                // 多租户下 kerberos login context 需要与已有值合并去重，而不是直接覆盖
                if (StringUtils.equalsIgnoreCase(keyStr, SecurityOptions.KERBEROS_LOGIN_CONTEXTS.key())
                        && StringUtils.isNotEmpty(value)) {

                    value = StringUtils.replacePattern(value, "\\s*", "");

                    String contexts = configuration.get(SecurityOptions.KERBEROS_LOGIN_CONTEXTS);
                    contexts = StringUtils.replacePattern(contexts, "\\s*", "");
                    contexts = StringUtils.isNotEmpty(contexts) ? String.format("%s,%s", value, contexts) : value;
                    List<String> contextsTmp = Arrays.asList(StringUtils.split(contexts, ","));
                    Set<String> contextsSet = new HashSet<>(contextsTmp);
                    value = StringUtils.join(contextsSet, ",");
                }
                configuration.setString(keyStr, value);
            }
        }

        configuration.setString(ConfigConstant.KEY_PROMGATEWAY_JOBNAME, jobClient.getJobId());

        if (flinkConfig.getFlinkHighAvailability()) {
            configuration.setString(HighAvailabilityOptions.HA_MODE, HighAvailabilityMode.ZOOKEEPER.toString());
            configuration.setString(HighAvailabilityOptions.HA_CLUSTER_ID, jobClient.getJobId());
        }

        configuration.setString(YarnConfigOptions.APPLICATION_NAME, jobClient.getJobName());

        if (StringUtils.isNotBlank(flinkConfig.getPluginLoadMode())
                && ConfigConstant.FLINK_PLUGIN_SHIPFILE_LOAD.equalsIgnoreCase(flinkConfig.getPluginLoadMode())) {
            configuration.setString(ConfigConstant.FLINKX_PLUGIN_LOAD_MODE, flinkConfig.getPluginLoadMode());
        }

        // class load
        String classloaderCache = configuration.getString(ClassLoaderType.CLASSLOADER_DTSTACK_CACHE, ClassLoaderType.CLASSLOADER_DTSTACK_CACHE_TRUE);
        configuration.setString(ClassLoaderType.CLASSLOADER_DTSTACK_CACHE, classloaderCache);
        // 与 session 模式一致：AM 侧原生 flink-dist 只认 parent-first/child-first，不支持的取值提交前直接失败
        FlinkUtil.validateClassLoaderResolveOrder(configuration);
        if (jobClient.getJobType() == EJobType.SQL || jobClient.getJobType() == EJobType.SYNC) {
            // 1.16 中该配置项为 List<String>，合并逻辑收敛到 FlinkUtil
            FlinkUtil.mergeParentFirstLoaderPatterns(configuration, ConfigConstant.PARENT_FIRST_LOADER_PATTERNS_DEFAULT);
        }

        return configuration;
    }

    /** 收集需要随作业上传的资源文件，并写入 keytab/krb5 等安全配置；重名 keytab 加随机前缀避免覆盖 */
    private List<File> getResourceFilesAndSetSecurityConfig(JobClient jobClient, Configuration config) throws IOException {
        Map<String, File> resources = new HashMap<>();
        String remoteDir = flinkConfig.getRemoteDir();

        // resource files
        // 提交前已把 add file 的远程文件下载到任务目录，这里统一作为 ship 文件上传
        String taskWorkspace = FlinkUtil.getTaskWorkspace(jobClient.getJobId());
        String taskResourceDirPath = taskWorkspace + ConfigConstant.SP + "resource";
        File taskResourceDir = new File(taskResourceDirPath);
        File[] taskResourceDirFiles = taskResourceDir.listFiles();
        if (taskResourceDirFiles != null && taskResourceDirFiles.length > 0) {
            for (File file : taskResourceDirFiles) {
                String fileName = file.getName();
                resources.put(fileName, file);
            }
        }

        // 任务提交keytab
        String clusterKeytabDirPath = com.dtstack.taier.pluginapi.constrant.ConfigConstant.LOCAL_KEYTAB_DIR_PARENT + remoteDir;
        File clusterKeytabDir = new File(clusterKeytabDirPath);
        File[] clusterKeytabFiles = clusterKeytabDir.listFiles();

        if (clusterKeytabFiles != null && clusterKeytabFiles.length > 0) {
            for (File file : clusterKeytabFiles) {
                String fileName = file.getName();
                String keytabPath = file.getAbsolutePath();
                String keytabFileName = flinkConfig.getPrincipalFile();

                // 用户资源里出现同名 keytab 时，加随机前缀复制一份，避免与上传的提交 keytab 相互覆盖
                if (resources.containsKey(fileName) && StringUtils.endsWith(fileName, "keytab")) {
                    String newFileName = String.format("%s-%s", RandomStringUtils.randomAlphanumeric(4), fileName);
                    keytabPath = String.format("%s/%s", taskResourceDirPath, newFileName);
                    FileUtils.copyFile(file, new File(keytabPath));
                }

                // 只有 principalFile 指定的那个 keytab 用于登录，其余仅作为文件上传
                if (StringUtils.equals(fileName, keytabFileName)) {
                    String principal = flinkConfig.getPrincipal();
                    if (StringUtils.isEmpty(principal)) {
                        // 未显式配置 principal 时从 keytab 中解析，减少人工配置错误
                        principal = KerberosUtils.getPrincipal(keytabPath);
                    }
                    config.setString(SecurityOptions.KERBEROS_LOGIN_KEYTAB, keytabPath);
                    config.setString(SecurityOptions.KERBEROS_LOGIN_PRINCIPAL, principal);
                    continue;
                }
            }

            // krb5.conf 复制到任务目录，保证集群端能拿到与本地一致的 kerberos 域配置
            String[] kerberosFiles = KerberosUtils.getKerberosFile(flinkConfig, null);
            String krb5Path = kerberosFiles[1];
            String newKrb5Path = taskWorkspace + ConfigConstant.SP + Utils.KRB5_FILE_NAME;
            FileUtils.copyFile(new File(krb5Path), new File(newKrb5Path));
            resources.put(Utils.KRB5_FILE_NAME, new File(newKrb5Path));
        }

        // set krb5.conf
        // krb5.conf 以配置项形式下发即可，无需再作为 ship 文件重复上传
        if (resources.containsKey(Utils.KRB5_FILE_NAME)) {
            config.setString(SecurityOptions.KERBEROS_KRB5_PATH, resources.get(Utils.KRB5_FILE_NAME).getAbsolutePath());
            resources.remove(Utils.KRB5_FILE_NAME);
        }

        return new ArrayList<>(resources.values());
    }


    /**
     * flink rest client listener
     */
    private class ClusterClientRemovalListener implements RemovalListener<String, ClusterClient> {

        /** 缓存淘汰时关闭客户端，避免连接与线程泄漏 */
        @Override
        public void onRemoval(RemovalNotification<String, ClusterClient> notification) {
            LOG.info("key={},value={},reason={}", notification.getKey(), notification.getValue(), notification.getCause());
            if (notification.getValue() != null) {
                try {
                    notification.getValue().close();
                } catch (Exception ex) {
                    LOG.info("[ClusterClientCache] Could not properly shutdown cluster client.", ex);
                }
            }
        }
    }

    /**
     * 在任务执行成功后放入缓存
     */
    public void dealWithDeployCluster(String applicationId, ClusterClient<ApplicationId> clusterClient) {
        perJobClientCache.put(applicationId, clusterClient);
    }

    /**
     * kill application which name and queue are the same as this jobClient
     * when run in stream-computing mode
     */
    public void deleteTaskIfExist(JobClient jobClient) {
        // 批任务本身是短生命周期且可并存，只有流任务需要保证同名唯一
        if (ComputeType.BATCH.equals(jobClient.getComputeType())) {
            return;
        }
        try {
            String taskName = jobClient.getJobName();
            String queueName = flinkConfig.getQueue();
            YarnClient yarnClient = getYarnClient();

            // 只看未结束的状态，已结束的应用无需清理
            EnumSet<YarnApplicationState> enumSet = EnumSet.noneOf(YarnApplicationState.class);
            enumSet.add(YarnApplicationState.NEW);
            enumSet.add(YarnApplicationState.NEW_SAVING);
            enumSet.add(YarnApplicationState.SUBMITTED);
            enumSet.add(YarnApplicationState.ACCEPTED);
            enumSet.add(YarnApplicationState.RUNNING);

            // 队列用 endsWith 是因为 yarn 返回的是完整队列路径（如 root.default）
            List<ApplicationReport> existApps = yarnClient.getApplications(enumSet).stream().
                    filter(report -> report.getQueue().endsWith(queueName))
                    .filter(report -> report.getName().equals(taskName))
                    .collect(Collectors.toList());

            for (ApplicationReport report : existApps) {
                ApplicationId appId = report.getApplicationId();
                LOG.info("try to kill application " + appId.toString() + " which name is " + report.getName());
                yarnClient.killApplication(appId);
            }
        } catch (Exception e) {
            throw new PluginDefineException("Delete task error");
        }
    }

}
