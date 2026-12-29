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

package com.dtstack.taier.scheduler.service;

import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.datasource.api.base.ClientCache;
import com.dtstack.taier.datasource.api.client.IHdfsFile;
import com.dtstack.taier.datasource.api.dto.HDFSContentSummary;
import com.dtstack.taier.datasource.api.dto.HdfsQueryDTO;
import com.dtstack.taier.datasource.api.dto.source.Hdfs3SourceDTO;
import com.dtstack.taier.datasource.api.dto.source.HdfsSourceDTO;
import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;
import com.dtstack.taier.scheduler.datasource.convert.engine.PluginInfoToSourceDTO;
import com.dtstack.taier.scheduler.executor.DatasourceOperator;
import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

@Service
public class HiveChainParamService {

    private static final Logger LOGGER = LoggerFactory.getLogger(HiveChainParamService.class);

    private final ClusterService clusterService;
    private final DatasourceOperator datasourceOperator;

    @Value("${job.chain.output.rootPath:/data/job}")
    private String rootPath;

    @Value("${job.chain.hdfs.fetch.row.limit:500}")
    private int rowLimit;

    @Value("${jobChain.outputParam.limitSize:2097152}")
    private long sizeLimit;

    public HiveChainParamService(ClusterService clusterService, DatasourceOperator datasourceOperator) {
        this.clusterService = clusterService;
        this.datasourceOperator = datasourceOperator;
    }

    public String outputPath(ScheduleJob job, String name) {
        ISourceDTO source = hdfsSource(job.getTenantId());
        String fs = source instanceof Hdfs3SourceDTO
                ? ((Hdfs3SourceDTO) source).getDefaultFS() : ((HdfsSourceDTO) source).getDefaultFS();
        if (StringUtils.isBlank(fs)) {
            throw new TaierDefineException("计算型输出未配置 HDFS 文件系统，实例：" + job.getJobId());
        }
        return StringUtils.removeEnd(fs, "/") + "/" + StringUtils.removeStart(StringUtils.removeEnd(rootPath, "/"), "/")
                + "/" + job.getTenantId() + "/" + temporaryTable(job, name);
    }

    public String exportSql(ScheduleJob job, String query, String path) {
        String select = StringUtils.removeEnd(query.trim(), ";");
        if (EScheduleJobType.SPARK_SQL.getType().equals(job.getTaskType())) {
            return "OUTPUT DIRECTORY '" + path + "' STORED AS ORC " + select;
        }
        return "INSERT OVERWRITE DIRECTORY '" + path + "' STORED AS ORC " + select;
    }

    public String read(Long tenantId, String path, Integer row, Integer column) {
        ISourceDTO source = hdfsSource(tenantId);
        boolean wholeColumn = row == null && column != null;
        HdfsQueryDTO query = HdfsQueryDTO.builder().hdfsPath(path).fileType("orc")
                .rowIndex(wholeColumn ? null : (row == null ? 0 : row))
                .colIndex(column == null ? 0 : column)
                .limit(rowLimit).isRecursion(false).build();
        List<String> values = ClientCache.getHdfs(source.getSourceType()).getHdfsWithJob(source, query);
        if (values == null || values.isEmpty() || (!wholeColumn && values.size() != 1)) {
            throw new TaierDefineException("无法从 ORC 输出目录取到指定结果：" + path);
        }
        return wholeColumn ? "(" + String.join(",", values) + ")" : values.get(0);
    }

    public void validate(Long tenantId, List<String> paths) {
        if (paths.isEmpty()) {
            return;
        }
        ISourceDTO source = hdfsSource(tenantId);
        for (String path : paths) {
            HDFSContentSummary summary = ClientCache.getHdfs(source.getSourceType()).getContentSummary(source, path);
            if (summary == null || !Boolean.TRUE.equals(summary.getIsExists())) {
                throw new TaierDefineException("计算型输出路径不存在：" + path);
            }
            if (summary.getSpaceConsumed() != null && summary.getSpaceConsumed() > sizeLimit) {
                throw new TaierDefineException("计算型输出超过 " + sizeLimit + " 字节：" + path);
            }
        }
    }

    public String readScript(Long tenantId, String path) {
        ISourceDTO source = hdfsSource(tenantId);
        return ClientCache.getHdfs(source.getSourceType()).getHdfsWithScript(source, path);
    }

    public void uploadScriptFiles(Long tenantId, String localDir, List<String> paths) throws IOException {
        ISourceDTO source = hdfsSource(tenantId);
        IHdfsFile hdfs = ClientCache.getHdfs(source.getSourceType());
        for (String path : paths) {
            Path local = Paths.get(localDir, StringUtils.substringAfterLast(path, "/"));
            if (!Files.isRegularFile(local)) {
                throw new TaierDefineException("脚本未生成计算型输出文件：" + local);
            }
            if (Files.size(local) > sizeLimit) {
                throw new TaierDefineException("脚本计算型输出超过 " + sizeLimit + " 字节：" + local);
            }
            if (!hdfs.uploadInputStreamToHdfs(source, Files.readAllBytes(local), path)) {
                throw new TaierDefineException("脚本计算型输出上传失败：" + path);
            }
        }
    }

    /** 失败终态已落库，尽力清理本次实例写出的目录。 */
    public void clean(Long tenantId, List<String> paths) {
        for (String path : paths) {
            try {
                ISourceDTO source = hdfsSource(tenantId);
                if (Boolean.TRUE.equals(ClientCache.getHdfs(source.getSourceType()).getContentSummary(source, path).getIsExists())
                        && !ClientCache.getHdfs(source.getSourceType()).delete(source, path, true)) {
                    LOGGER.warn("计算型输出路径清理失败：{}", path);
                }
            } catch (Exception e) {
                LOGGER.warn("计算型输出路径清理异常：{}", path, e);
            }
        }
    }

    private ISourceDTO hdfsSource(Long tenantId) {
        // 复用租户的 Hadoop 组件配置及认证信息。
        JSONObject pluginInfo = clusterService.pluginInfoJSON(
                tenantId, EScheduleJobType.HADOOP_MR.getType(), null, null, null);
        datasourceOperator.handleHdfsPluginInfo(pluginInfo, tenantId);
        return PluginInfoToSourceDTO.getSourceDTO(pluginInfo.toJSONString());
    }

    private String temporaryTable(ScheduleJob job, String name) {
        String key = job.getJobId() + ":" + name;
        return "output_" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
    }
}
