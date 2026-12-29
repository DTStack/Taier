package com.dtstack.taier.scheduler;

import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.enums.EScheduleType;
import com.dtstack.taier.common.env.EnvironmentContext;
import com.dtstack.taier.common.source.SourceDTOLoader;
import com.dtstack.taier.datasource.api.base.ClientCache;
import com.dtstack.taier.datasource.api.client.IJob;
import com.dtstack.taier.datasource.api.dto.JobParam;
import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;
import com.dtstack.taier.datasource.api.dto.source.RdbmsSourceDTO;
import com.dtstack.taier.datasource.api.exception.SourceException;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.pluginapi.JobIdentifier;
import com.dtstack.taier.pluginapi.constrant.JobResultConstant;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.pluginapi.pojo.JobResult;
import com.dtstack.taier.pluginapi.pojo.JudgeResult;
import com.dtstack.taier.scheduler.service.ChainParamSupport;
import com.dtstack.taier.scheduler.service.ScheduleChainParamService;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static com.dtstack.taier.datasource.api.dto.JobResult.JOB_ID_KEY;

@Component
public class DataSourceXOperator implements TaskOperator {

    private static final Logger LOGGER = LoggerFactory.getLogger(DataSourceXOperator.class);

    private final SourceDTOLoader sourceDTOLoader;
    private final EnvironmentContext environmentContext;
    private final ScheduleChainParamService scheduleChainParamService;

    public DataSourceXOperator(@Lazy SourceDTOLoader sourceDTOLoader, EnvironmentContext environmentContext,
                               @Lazy ScheduleChainParamService scheduleChainParamService) {
        this.sourceDTOLoader = sourceDTOLoader;
        this.environmentContext = environmentContext;
        this.scheduleChainParamService = scheduleChainParamService;
    }

    @Override
    public JudgeResult judgeSlots(JobClient jobClient) {
        // 同步执行沿用提交线程池和数据源代理线程池的并发限制。
        return JudgeResult.ok();
    }

    @Override
    public JobResult submitJob(JobClient jobClient) {
        jobClient.doStatusCallBack(TaskStatus.RUNNING.getStatus());
        ISourceDTO sourceDTO = buildSourceDTO(jobClient);
        IJob job = ClientCache.getJob(sourceDTO.getSourceType());
        JobParam jobParam = buildJobParam(jobClient, sourceDTO);
        com.dtstack.taier.datasource.api.dto.JobResult result = job.submitJob(sourceDTO, jobParam);
        return handleJobResult(jobClient, jobParam, result);
    }

    private ISourceDTO buildSourceDTO(JobClient jobClient) {
        ISourceDTO sourceDTO = sourceDTOLoader.buildSourceDTO(jobClient.getDatasourceId());
        if (sourceDTO instanceof RdbmsSourceDTO) {
            try {
                ((RdbmsSourceDTO) sourceDTO).setProperties(JSONObject.toJSONString(jobClient.getConfProperties()));
            } catch (Exception e) {
                LOGGER.warn("jobId:{} failed to apply SQL task properties, using datasource defaults", jobClient.getJobId());
            }
        }
        return sourceDTO;
    }

    private JobParam buildJobParam(JobClient jobClient, ISourceDTO sourceDTO) {
        JobParam jobParam = JobParam.builder().jobId(jobClient.getJobId()).sql(jobClient.getSql()).build();
        Integer taskType = jobClient.getTaskType();
        // 仅配置链路输入时 chainOutput 为 false，临时任务仍需要预览。
        if (EScheduleType.TEMP_JOB.getType().equals(jobClient.getType())
                && jobClient.getChainOutput() != null && ChainParamSupport.isRdb(taskType)) {
            jobParam.setPreviewLimit(environmentContext.getSelectLimit());
        }
        if (Boolean.TRUE.equals(jobClient.getChainOutput()) && !EScheduleJobType.HIVE_SQL.getType().equals(taskType)) {
            jobParam.setOutputSql(scheduleChainParamService.listOutputSql(jobClient.getJobId()));
            if (!jobParam.getOutputSql().isEmpty() && EScheduleJobType.DORIS_SQL.getType().equals(taskType)) {
                ChainParamSupport.validateDorisDatasource(sourceDTO.getSourceType());
            }
        }
        return jobParam;
    }

    private JobResult handleJobResult(JobClient jobClient, JobParam jobParam,
                                      com.dtstack.taier.datasource.api.dto.JobResult result) {
        if (result == null) {
            throw new SourceException("Datasource job returned no result");
        }
        String jobId = result.getData(JOB_ID_KEY);
        if (StringUtils.isBlank(jobId)) {
            return JobResult.createErrorResult(result.getCheckRetry(),
                    StringUtils.defaultIfBlank(result.getMsgInfo(), "Datasource job returned no job ID"));
        }
        handleChainOutput(jobClient, jobParam, result);
        JobResult finished = JobResult.createFinishedResult(jobId);
        if (result.getPreviewRows() != null && !result.getPreviewRows().isEmpty()) {
            finished.getExtraInfoJson().put(JobResultConstant.SQL_PREVIEW_ROWS, result.getPreviewRows());
        }
        return finished;
    }

    private void handleChainOutput(JobClient jobClient, JobParam jobParam,
                                   com.dtstack.taier.datasource.api.dto.JobResult result) {
        if (!Boolean.TRUE.equals(jobClient.getChainOutput())) {
            return;
        }
        if (EScheduleJobType.HIVE_SQL.getType().equals(jobClient.getTaskType())) {
            scheduleChainParamService.validateOrcOutputs(jobClient.getJobId(), jobClient.getTenantId());
        } else if (!jobParam.getOutputSql().isEmpty()) {
            scheduleChainParamService.saveSqlResults(jobClient.getJobId(), jobParam.getOutputSql(), result.getOutputResults());
        }
    }

    @Override
    public TaskStatus getJobStatus(JobIdentifier jobIdentifier) {
        // 同步任务正常完成时不参与轮询。恢复已提交的任务时没有可查询的句柄，沿用原有失败处理。
        return TaskStatus.FAILED;
    }

    @Override
    public String getEngineLog(JobIdentifier jobIdentifier) {
        return "";
    }

    @Override
    public JobResult stopJob(JobClient jobClient) {
        return JobResult.createErrorResult(false, "Synchronous SQL jobs do not support cancellation");
    }
}
