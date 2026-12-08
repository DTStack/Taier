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

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.dtstack.taier.common.enums.Deleted;
import com.dtstack.taier.common.enums.EParamType;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.enums.EScheduleType;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.dao.domain.ChainParamType;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleJobChainOutputParam;
import com.dtstack.taier.dao.domain.ScheduleJobJob;
import com.dtstack.taier.dao.domain.ScheduleTaskChainParam;
import com.dtstack.taier.dao.dto.ScheduleTaskParamShade;
import com.dtstack.taier.dao.mapper.ScheduleJobChainOutputParamMapper;
import com.dtstack.taier.dao.mapper.ScheduleJobJobMapper;
import com.dtstack.taier.dao.mapper.ScheduleJobMapper;
import com.dtstack.taier.dao.mapper.ScheduleTaskChainParamMapper;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.scheduler.server.pipeline.ChainParamRenderer;
import com.dtstack.taier.scheduler.server.pipeline.JobParamReplace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class ScheduleChainParamService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScheduleChainParamService.class);
    private static final DateTimeFormatter CYCLE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Value("${engine.close.chain.param.clean:false}")
    private boolean closePreviousCycleCleanup;

    @Value("${engine.open.chain.param.retain.day:3}")
    private int previousCycleRetainDays;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ScheduleTaskChainParamMapper taskParamMapper;
    private final ScheduleJobChainOutputParamMapper outputMapper;
    private final ScheduleJobJobMapper dependencyMapper;
    private final ScheduleJobMapper jobMapper;
    private final HiveChainParamService hiveChainParamService;

    public ScheduleChainParamService(ScheduleTaskChainParamMapper taskParamMapper,
                                     ScheduleJobChainOutputParamMapper outputMapper,
                                     ScheduleJobJobMapper dependencyMapper,
                                     ScheduleJobMapper jobMapper,
                                     HiveChainParamService hiveChainParamService) {
        this.taskParamMapper = taskParamMapper;
        this.outputMapper = outputMapper;
        this.dependencyMapper = dependencyMapper;
        this.jobMapper = jobMapper;
        this.hiveChainParamService = hiveChainParamService;
    }

    @Transactional(rollbackFor = Exception.class)
    public void prepare(ScheduleJob job, Map<String, Object> action, List<ScheduleTaskParamShade> ordinaryParams) {
        boolean temporary = EScheduleType.TEMP_JOB.getType().equals(job.getType());
        List<ScheduleTaskChainParam> definitions = temporary
                ? JSON.parseArray((String) action.remove("chainParams"), ScheduleTaskChainParam.class)
                : taskParamMapper.selectList(
                Wrappers.lambdaQuery(ScheduleTaskChainParam.class)
                        .eq(ScheduleTaskChainParam::getTaskId, job.getTaskId())
                        .orderByAsc(ScheduleTaskChainParam::getId));
        if (definitions == null || definitions.isEmpty()) {
            return;
        }
        action.put("chainOutput", false);
        if (ordinaryParams != null) {
            // 同名自定义参数由链路输入提供。
            ordinaryParams.removeIf(param -> (EParamType.CUSTOMIZE_TYPE.getType().equals(param.getType())
                    || Objects.toString(param.getParamCommand(), "").isEmpty())
                    && definitions.stream().anyMatch(definition -> Integer.valueOf(ChainParamType.INPUT).equals(definition.getType())
                    && Objects.equals(definition.getParamName(), param.getParamName())));
        }
        Map<String, ScheduleTaskChainParam> inputs = new HashMap<>();
        Map<String, ScheduleTaskParamShade> ordinary = new HashMap<>();
        if (ordinaryParams != null) {
            ordinaryParams.forEach(param -> ordinary.putIfAbsent(param.getParamName(), param));
        }
        for (ScheduleTaskChainParam definition : definitions) {
            ChainParamSupport.validate(job.getTaskType(), definition);
            // 普通参数沿用现有替换优先级。
            if (Integer.valueOf(ChainParamType.INPUT).equals(definition.getType())
                    && !ordinary.containsKey(definition.getParamName())) {
                inputs.put(definition.getParamName(), definition);
            }
        }
        Map<Long, ScheduleJob> parents = new HashMap<>();
        Map<String, ScheduleJobChainOutputParam> resolvedInputs = new HashMap<>();
        for (String key : new String[]{"sqlText", "job"}) {
            Object script = action.get(key);
            if (script instanceof String) {
                action.put(key, ChainParamRenderer.render((String) script, inputs.keySet(), (name, row, col) -> {
                    ScheduleJobChainOutputParam output = resolvedInputs.computeIfAbsent(
                            name, ignored -> temporary
                                    ? readTemporaryInput(job, inputs.get(name)) : readInput(job, inputs.get(name), parents));
                    return inputValue(job.getTenantId(), output, name, row, col);
                }));
            }
        }

        List<ScheduleJobChainOutputParam> outputs = new ArrayList<>();
        for (ScheduleTaskChainParam definition : definitions) {
            if (Integer.valueOf(ChainParamType.OUTPUT).equals(definition.getType())) {
                ScheduleJobChainOutputParam output = buildOutput(job, definition, ordinary, ordinaryParams);
                outputs.add(output);
                if (ChainParamSupport.writesOrc(job.getTaskType())
                        && Integer.valueOf(ChainParamType.SQL_RESULT).equals(output.getOutputParamType())) {
                    String sql = String.valueOf(action.getOrDefault("sqlText", ""));
                    action.put("sqlText", sql + "\n;\n" + hiveChainParamService.exportSql(
                            job, output.getParamCommand(), output.getParamValue()));
                }
            }
        }
        if (outputs.isEmpty()) {
            return;
        }
        action.put("chainOutput", true);
        // 重建同一实例时替换本实例的记录，其他临时实例的输出保留到本实例成功。
        outputMapper.delete(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                .eq(ScheduleJobChainOutputParam::getJobId, job.getJobId()));
        outputs.forEach(outputMapper::insert);
    }

    private ScheduleJobChainOutputParam buildOutput(ScheduleJob job, ScheduleTaskChainParam definition,
                                                    Map<String, ScheduleTaskParamShade> ordinary,
                                                    List<ScheduleTaskParamShade> ordinaryParams) {
        String value = definition.getParamCommand();
        String parsedCommand = null;
        if (Integer.valueOf(ChainParamType.CUSTOM).equals(definition.getOutputParamType())) {
            ScheduleTaskParamShade source = ordinary.get(value);
            value = source == null ? null : JobParamReplace.convertParam(source.getType(), source.getParamName(),
                    source.getParamCommand(), job.getCycTime(), job.getTaskId());
        } else if (Integer.valueOf(ChainParamType.SQL_RESULT).equals(definition.getOutputParamType())
                && (ChainParamSupport.writesOrc(job.getTaskType()) || ChainParamSupport.writesScriptText(job.getTaskType()))) {
            value = hiveChainParamService.outputPath(job, definition.getParamName());
        } else if (Integer.valueOf(ChainParamType.SQL_RESULT).equals(definition.getOutputParamType())
                && ChainParamSupport.isRdb(job.getTaskType())) {
            if (value == null || !value.trim().toLowerCase(Locale.ROOT).matches("(?s)select\\b.*")) {
                throw new TaierDefineException("计算型输出参数必须使用 SELECT：" + definition.getParamName());
            }
            parsedCommand = JobParamReplace.paramReplace(value, ordinaryParams, job.getCycTime());
            value = null;
        } else if (!Integer.valueOf(ChainParamType.CONSTANT).equals(definition.getOutputParamType())) {
            throw new TaierDefineException("暂不支持此输出参数类型：" + definition.getParamName());
        }
        ScheduleJobChainOutputParam output = new ScheduleJobChainOutputParam();
        output.setJobId(job.getJobId());
        output.setJobType(job.getType());
        output.setTaskId(job.getTaskId());
        output.setTaskType(job.getTaskType());
        output.setParamName(definition.getParamName());
        output.setOutputParamType(definition.getOutputParamType());
        output.setParamCommand(definition.getParamCommand());
        output.setParsedParamCommand(parsedCommand);
        output.setParamValue(value);
        return output;
    }

    private ScheduleJobChainOutputParam readInput(ScheduleJob job, ScheduleTaskChainParam input,
                                                   Map<Long, ScheduleJob> parents) {
        ScheduleJob parent = parents.computeIfAbsent(input.getFatherTaskId(), taskId -> findParent(job, taskId));
        ScheduleJobChainOutputParam output = parent == null ? null : outputMapper.selectOne(
                Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                        .eq(ScheduleJobChainOutputParam::getJobId, parent.getJobId())
                        .eq(ScheduleJobChainOutputParam::getParamName, input.getFatherParamName()));
        if (output == null || output.getParamValue() == null) {
            throw new TaierDefineException("找不到可用的上游输出，实例：" + job.getJobId()
                    + "，输入：" + input.getParamName() + "，上游任务：" + input.getFatherTaskId()
                    + "，上游实例：" + (parent == null ? "无" : parent.getJobId())
                    + "，输出：" + input.getFatherParamName());
        }
        return output;
    }

    private ScheduleJobChainOutputParam readTemporaryInput(ScheduleJob job, ScheduleTaskChainParam input) {
        ScheduleJobChainOutputParam output = outputMapper.findLatestSuccessfulTemporaryOutput(
                job.getTenantId(), input.getFatherTaskId(), input.getFatherParamName(),
                EScheduleType.TEMP_JOB.getType(), TaskStatus.FINISHED.getStatus(), Deleted.NORMAL.getStatus());
        if (output == null) {
            throw new TaierDefineException("找不到上游临时输出，任务：" + input.getFatherTaskId()
                    + "，输出：" + input.getFatherParamName() + "，输入：" + input.getParamName());
        }
        return output;
    }

    private static boolean isFileOutput(ScheduleJobChainOutputParam output) {
        return Integer.valueOf(ChainParamType.SQL_RESULT).equals(output.getOutputParamType())
                && (ChainParamSupport.writesOrc(output.getTaskType()) || ChainParamSupport.writesScriptText(output.getTaskType()))
                && output.getParamValue() != null;
    }

    private void cleanFilesAfterCommit(Long tenantId, List<String> paths) {
        if (paths.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
                @Override
                public void afterCommit() {
                    hiveChainParamService.clean(tenantId, paths);
                }
            });
        } else {
            hiveChainParamService.clean(tenantId, paths);
        }
    }

    /** 按创建时间及实例类别分批回收终态输出。正在运行的实例仍可回填。 */
    @Transactional(rollbackFor = Exception.class)
    public long cleanExpiredOutputs(long afterId, LocalDateTime cutoff, boolean temporary) {
        List<ScheduleJobChainOutputParam> batch = outputMapper.selectList(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                .gt(ScheduleJobChainOutputParam::getId, afterId)
                .lt(ScheduleJobChainOutputParam::getGmtCreate, Timestamp.valueOf(cutoff))
                .in(ScheduleJobChainOutputParam::getJobType, temporary
                        ? Arrays.asList(EScheduleType.TEMP_JOB.getType())
                        : Arrays.asList(EScheduleType.NORMAL_SCHEDULE.getType(), EScheduleType.FILL_DATA.getType()))
                .orderByAsc(ScheduleJobChainOutputParam::getId).last("LIMIT 100"));
        if (batch.isEmpty()) {
            return -1L;
        }
        Map<String, List<ScheduleJobChainOutputParam>> byJob = batch.stream()
                .collect(Collectors.groupingBy(ScheduleJobChainOutputParam::getJobId));
        byJob.forEach((jobId, rows) -> {
            ScheduleJob job = findJob(jobId);
            if (job == null) {
                // 文件回收需要实例的租户信息，保留无法定位文件归属的记录。
                rows.stream().filter(row -> !isFileOutput(row)).forEach(row -> outputMapper.deleteById(row.getId()));
            } else if (TaskStatus.isStopped(job.getStatus())) {
                deleteOutputRows(job.getTenantId(), rows);
            }
        });
        return batch.get(batch.size() - 1).getId();
    }

    private void deleteOutputRows(Long tenantId, List<ScheduleJobChainOutputParam> rows) {
        if (rows.isEmpty()) {
            return;
        }
        outputMapper.deleteBatchIds(rows.stream().map(ScheduleJobChainOutputParam::getId).collect(Collectors.toList()));
        cleanFilesAfterCommit(tenantId, rows.stream().filter(ScheduleChainParamService::isFileOutput)
                .map(ScheduleJobChainOutputParam::getParamValue).distinct().collect(Collectors.toList()));
    }

    private ScheduleJob findJob(String jobId) {
        return jobMapper.selectOne(Wrappers.lambdaQuery(ScheduleJob.class)
                .eq(ScheduleJob::getJobId, jobId).last("LIMIT 1"));
    }

    private void cleanPreviousCycle(String jobId) {
        if (closePreviousCycleCleanup) {
            return;
        }
        ScheduleJob job = findJob(jobId);
        if (job == null || !EScheduleType.NORMAL_SCHEDULE.getType().equals(job.getType()) || job.getCycTime() == null
                || !ChainParamSupport.supportsOutput(job.getTaskType())) {
            return;
        }
        ScheduleJob previous = jobMapper.selectOne(Wrappers.lambdaQuery(ScheduleJob.class)
                .eq(ScheduleJob::getTaskId, job.getTaskId())
                .eq(ScheduleJob::getTenantId, job.getTenantId())
                .eq(ScheduleJob::getType, job.getType())
                .eq(ScheduleJob::getIsDeleted, Deleted.NORMAL.getStatus())
                .lt(ScheduleJob::getCycTime, job.getCycTime())
                .orderByDesc(ScheduleJob::getCycTime).last("LIMIT 1"));
        if (previous == null || !TaskStatus.isStopped(previous.getStatus())) {
            return;
        }
        if (previousCycleRetainDays > 0) {
            LocalDateTime cutoff = LocalDateTime.parse(job.getCycTime(), CYCLE_TIME)
                    .minusDays(previousCycleRetainDays + 1L);
            if (LocalDateTime.parse(previous.getCycTime(), CYCLE_TIME).isAfter(cutoff)) {
                return;
            }
        }
        deleteOutputRows(job.getTenantId(), outputMapper.selectList(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                .eq(ScheduleJobChainOutputParam::getJobId, previous.getJobId())));
    }

    private void schedulePreviousOutputCleanup(String jobId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
            @Override
            public void afterCommit() {
                try {
                    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
                    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    transaction.execute(status -> {
                        ScheduleJob job = findJob(jobId);
                        if (job != null && EScheduleType.TEMP_JOB.getType().equals(job.getType())) {
                            cleanPreviousTemporaryOutputs(job);
                        } else {
                            cleanPreviousCycle(jobId);
                        }
                        return null;
                    });
                } catch (Exception e) {
                    LOGGER.warn("清理历史链路输出失败，实例：{}", jobId, e);
                }
            }
        });
    }

    private String inputValue(Long tenantId, ScheduleJobChainOutputParam output, String name, Integer row, Integer col) {
        if (!Integer.valueOf(ChainParamType.SQL_RESULT).equals(output.getOutputParamType())) {
            if (col != null) {
                throw new TaierDefineException("标量输入参数不支持下标：" + name);
            }
            return output.getParamValue();
        }
        if (ChainParamSupport.writesOrc(output.getTaskType())) {
            return hiveChainParamService.read(tenantId, output.getParamValue(), row, col);
        }
        if (ChainParamSupport.writesScriptText(output.getTaskType())) {
            if (col != null) {
                throw new TaierDefineException("脚本计算型输入参数不支持下标：" + name);
            }
            return hiveChainParamService.readScript(tenantId, output.getParamValue());
        }
        if (!ChainParamSupport.isRdb(output.getTaskType())) {
            throw new TaierDefineException("暂不支持此任务的计算型输出：" + name);
        }
        List<List> rows = JSON.parseArray(output.getParamValue(), List.class);
        if (row == null && col != null) {
            List<String> values = new ArrayList<>();
            for (List<?> data : rows) {
                if (data != null && col < data.size()) {
                    values.add(String.valueOf(data.get(col)));
                }
            }
            return "(" + String.join(",", values) + ")";
        }
        int rowIndex = row == null ? 0 : row;
        int columnIndex = col == null ? 0 : col;
        if (rowIndex >= rows.size() || columnIndex >= rows.get(rowIndex).size()) {
            throw new TaierDefineException("计算型输入参数行列越界：" + name + "[" + rowIndex + "][" + columnIndex + "]");
        }
        return String.valueOf(rows.get(rowIndex).get(columnIndex));
    }

    public Map<String, String> listOutputSql(String jobId) {
        Map<String, String> sql = new LinkedHashMap<>();
        outputMapper.selectList(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                .eq(ScheduleJobChainOutputParam::getJobId, jobId)
                .eq(ScheduleJobChainOutputParam::getOutputParamType, ChainParamType.SQL_RESULT)
                .isNotNull(ScheduleJobChainOutputParam::getParsedParamCommand)
                .orderByAsc(ScheduleJobChainOutputParam::getId))
                .forEach(output -> sql.put(output.getParamName(), output.getParsedParamCommand()));
        return sql;
    }

    public void validateOrcOutputs(String jobId, Long tenantId) {
        hiveChainParamService.validate(tenantId, listFileOutputs(jobId, EScheduleJobType.HIVE_SQL, EScheduleJobType.SPARK_SQL)
                .stream().map(ScheduleJobChainOutputParam::getParamValue).collect(Collectors.toList()));
    }

    public List<ScheduleJobChainOutputParam> listScriptOutputs(String jobId) {
        return listFileOutputs(jobId, EScheduleJobType.SHELL, EScheduleJobType.PYTHON);
    }

    public void validateScriptOutputs(String jobId, Long tenantId, String shellParams) throws IOException {
        List<String> paths = listScriptOutputs(jobId).stream()
                .map(ScheduleJobChainOutputParam::getParamValue).collect(Collectors.toList());
        if (paths.isEmpty()) {
            return;
        }
        JSONObject local = JSON.parseObject(shellParams);
        String localDir = local == null ? null : local.getString(ScriptService.CHAIN_OUTPUT_DIR);
        if (localDir != null) {
            hiveChainParamService.uploadScriptFiles(tenantId, localDir, paths);
        }
        hiveChainParamService.validate(tenantId, paths);
    }

    private List<ScheduleJobChainOutputParam> listFileOutputs(String jobId, EScheduleJobType... types) {
        return outputMapper.selectList(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                        .eq(ScheduleJobChainOutputParam::getJobId, jobId)
                        .in(ScheduleJobChainOutputParam::getTaskType,
                                Arrays.stream(types).map(EScheduleJobType::getType).collect(Collectors.toList()))
                        .eq(ScheduleJobChainOutputParam::getOutputParamType, ChainParamType.SQL_RESULT)
                        .isNotNull(ScheduleJobChainOutputParam::getParamValue)
                        .orderByAsc(ScheduleJobChainOutputParam::getId));
    }

    /** 回填全部计算结果，任一参数缺失时回滚本次写入。 */
    @Transactional(rollbackFor = Exception.class)
    public void saveSqlResults(String jobId, Map<String, String> outputSql, Map<String, List<List<String>>> results) {
        for (String name : outputSql.keySet()) {
            if (results == null || results.get(name) == null) {
                throw new TaierDefineException("缺少计算型输出结果，实例：" + jobId + "，输出：" + name);
            }
            ScheduleJobChainOutputParam output = new ScheduleJobChainOutputParam();
            output.setParamValue(JSON.toJSONString(results.get(name)));
            int updated = outputMapper.update(output, Wrappers.lambdaUpdate(ScheduleJobChainOutputParam.class)
                    .eq(ScheduleJobChainOutputParam::getJobId, jobId)
                    .eq(ScheduleJobChainOutputParam::getParamName, name)
                    .eq(ScheduleJobChainOutputParam::getOutputParamType, ChainParamType.SQL_RESULT));
            if (updated == 0) {
                throw new TaierDefineException("找不到待回填的输出，实例：" + jobId + "，输出：" + name);
            }
        }
    }

    private ScheduleJob findParent(ScheduleJob job, Long parentTaskId) {
        List<String> parentKeys = dependencyMapper.selectList(Wrappers.lambdaQuery(ScheduleJobJob.class)
                        .eq(ScheduleJobJob::getJobKey, job.getJobKey())
                        .eq(ScheduleJobJob::getTenantId, job.getTenantId())
                        .eq(ScheduleJobJob::getIsDeleted, Deleted.NORMAL.getStatus()))
                .stream().map(ScheduleJobJob::getParentJobKey).distinct().collect(Collectors.toList());
        if (parentKeys.isEmpty()) {
            return null;
        }
        return jobMapper.selectOne(Wrappers.lambdaQuery(ScheduleJob.class)
                .in(ScheduleJob::getJobKey, parentKeys)
                .eq(ScheduleJob::getTenantId, job.getTenantId())
                .eq(ScheduleJob::getTaskId, parentTaskId)
                .eq(ScheduleJob::getIsDeleted, Deleted.NORMAL.getStatus())
                .orderByAsc(ScheduleJob::getCycTime, ScheduleJob::getId)
                .last("LIMIT 1"));
    }

    private void cleanPreviousTemporaryOutputs(ScheduleJob job) {
        if (!EScheduleType.TEMP_JOB.getType().equals(job.getType())) {
            return;
        }
        deleteOutputRows(job.getTenantId(), outputMapper.listOlderSuccessfulTemporaryOutputs(
                job.getTenantId(), job.getTaskId(), job.getId(), job.getType(),
                TaskStatus.FINISHED.getStatus(), Deleted.NORMAL.getStatus()));
    }

    /** 实例运行失败并结束时，清理预生成的输出。 */
    public void complete(String jobId, Integer status) {
        if (TaskStatus.FINISHED.getStatus().equals(status)) {
            // 成功状态提交后再回收历史输出，清理异常不影响本次实例终态。
            schedulePreviousOutputCleanup(jobId);
        } else if (TaskStatus.getStoppedStatus().contains(status)) {
            List<String> paths = listFileOutputs(jobId, EScheduleJobType.HIVE_SQL, EScheduleJobType.SPARK_SQL,
                            EScheduleJobType.SHELL, EScheduleJobType.PYTHON)
                    .stream().map(ScheduleJobChainOutputParam::getParamValue).distinct().collect(Collectors.toList());
            outputMapper.delete(Wrappers.lambdaQuery(ScheduleJobChainOutputParam.class)
                    .eq(ScheduleJobChainOutputParam::getJobId, jobId));
            if (!paths.isEmpty()) {
                ScheduleJob job = findJob(jobId);
                if (job != null) {
                    cleanFilesAfterCommit(job.getTenantId(), paths);
                }
            }
        }
    }
}
