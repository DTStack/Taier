package com.dtstack.taier.datasource.api.base;

import com.dtstack.taier.datasource.api.client.IClient;
import com.dtstack.taier.datasource.api.client.IJob;
import com.dtstack.taier.datasource.api.dto.JobParam;
import com.dtstack.taier.datasource.api.dto.JobResult;
import com.dtstack.taier.datasource.api.dto.SqlQueryDTO;
import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;

import java.util.ArrayList;
import java.util.Map;

final class SyncSqlJob implements IJob {

    private final IClient client;

    SyncSqlJob(IClient client) {
        this.client = client;
    }

    @Override
    public JobResult submitJob(ISourceDTO source, JobParam jobParam) {
        SqlQueryDTO query = SqlQueryDTO.builder().sql(jobParam.getSql()).build();
        if (jobParam.getPreviewLimit() != null) {
            query.setLimit(jobParam.getPreviewLimit());
            query.setPreviewRows(new ArrayList<>());
        }
        JobResult result = JobResult.createSuccessResult(jobParam.getJobId());
        Map<String, String> outputSql = jobParam.getOutputSql();
        if (outputSql == null || outputSql.isEmpty()) {
            client.executeBatchQuery(source, query);
        } else {
            // 主 SQL 与输出查询共用连接，交给插件在一次批执行中完成。
            result.setOutputResults(client.executeBatchQuery(source, query, outputSql));
        }
        result.setPreviewRows(query.getPreviewRows());
        return result;
    }
}
