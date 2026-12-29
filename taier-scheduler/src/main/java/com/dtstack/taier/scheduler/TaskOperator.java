package com.dtstack.taier.scheduler;

import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.pluginapi.pojo.JobResult;
import com.dtstack.taier.pluginapi.pojo.JudgeResult;

/**
 * 调度任务的执行入口。同步任务由提交线程完成状态写回，异步任务由调度器跟踪引擎状态。
 */
public interface TaskOperator {

    JudgeResult judgeSlots(JobClient jobClient) throws Exception;

    /**
     * 返回本次执行结果。FINISHED 表示执行已结束，SUBMITTED 表示已提交到引擎。
     */
    JobResult submitJob(JobClient jobClient) throws Exception;

    TaskStatus getJobStatus(JobIdentifier jobIdentifier);

    String getEngineLog(JobIdentifier jobIdentifier);

    JobResult stopJob(JobClient jobClient) throws Exception;
}
