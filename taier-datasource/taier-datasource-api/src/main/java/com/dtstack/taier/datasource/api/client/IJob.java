package com.dtstack.taier.datasource.api.client;

import com.dtstack.taier.datasource.api.dto.JobParam;
import com.dtstack.taier.datasource.api.dto.JobResult;
import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;

public interface IJob {

    /**
     * 提交数据源作业。当前实现等待批执行结束后返回带作业 ID 的结果，执行异常原样抛出。
     */
    JobResult submitJob(ISourceDTO source, JobParam jobParam);
}
