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

package com.dtstack.taier.scheduler.server.condition;

import com.alibaba.fastjson.JSON;
import com.dtstack.taier.common.enums.Deleted;
import com.dtstack.taier.common.enums.JobCheckStatus;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.dto.ScheduleTaskParamShade;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.scheduler.server.pipeline.JobParamReplace;
import com.dtstack.taier.scheduler.service.ScheduleJobService;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 条件分支任务处理
 *
 * <p>根据分支表达式计算结果，放行命中的下游任务，并将未命中分支的整棵下游子树置为自动取消。
 * 参数替换仅支持 #param / ${param}。
 *
 * <p>整体流程（由 {@code UnnecessaryPreprocessJobPipeline.pipeline} 触发，条件分支任务不提交引擎，
 * 在 pipeline 内完成判定、下游跳过与自身收尾）：
 * <pre>
 * 1. readyForTaskStartTrigger：将 sql_text 中的 #param / ${param} 替换为运行时真实值
 * 2. handleConditionTask：解析分支配置 JSON，逐条 SpEL 求值，收集命中分支的下游 taskId
 * 3. handleSubJob：
 *    - 同周期无下游            → 自身 FINISHED
 *    - 有下游但第一层全部未命中 → 自身 AUTOCANCELED，下游整棵子树 AUTOCANCELED
 *    - 至少命中一个            → 自身 FINISHED，未命中的下游整棵子树 AUTOCANCELED
 * 4. cancelChildTask：对第一层未命中实例递归展开同周期下游子树，统一置 AUTOCANCELED
 * 5. 被取消实例写入「条件分支未命中」日志指纹（CONDITION_AUTO_CANCEL_KEY），供
 *    WorkFlowSubmitInterceptor（工作流收敛忽略）与 JobUpStreamSubmitInterceptor（依赖闸口级联）识别
 * </pre>
 */
@Component
public class ConditionBranchJobStartTrigger {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConditionBranchJobStartTrigger.class);

    /**
     * EL parser
     */
    private static final ExpressionParser EXPRESSION_PARSER = new SpelExpressionParser();

    /**
     * evaluation context
     */
    private static final StandardEvaluationContext CONTEXT = new StandardEvaluationContext();

    /**
     * 分支条件输出日志格式
     */
    private static final String INFO_FORMAT = "分支\"%s\": %s ";

    /**
     * 错误信息格式
     */
    private static final String ERROR_FORMAT = "msg: %s";

    /**
     * 条件分支缺失参数提示格式
     */
    private static final String MISSING_PARAM_LOG_FORMAT =
            "conditions not met, missing params: %s, real execute condition: %s";

    /**
     * 条件分支正常未命中提示格式
     */
    private static final String CONDITION_NOT_MATCH_LOG_FORMAT = "conditions not met, real execute condition: %s";

    /**
     * 条件分支参数占位符格式，仅检测仍未替换的 #param
     */
    private static final Pattern CONDITION_PARAM_PATTERN = Pattern.compile("#([A-Za-z0-9_.]+)");

    public static final String CONDITION_AUTO_CANCEL_KEY =
            JobCheckStatus.CONDITION_PARENT_JOB_AUTO_CANCELED.getMsg();

    @Autowired
    private ScheduleJobService scheduleJobService;

    /**
     * 参数替换
     *
     * <p>#param 与 ${param} 均支持，按完整变量名匹配；无对应参数时保留原占位符
     * （保留的 #param 会在 {@link #handleCondition} 中被判定为缺失参数而未命中）。
     *
     * <p>场景示例：
     * <pre>
     * 输入：
     *   sql     = [{"name":"订单量达标","condition":"#amount > 1000","childTaskIdList":[1024,1025]}]
     *   params  = [{paramName:"amount", type:CUSTOM, paramCommand:"1500"}]   // 调度参数已配 amount=1500
     *   cycTime = "20261209100000"                                           // 系统参数按此时间求值
     * 输出：
     *   [{"name":"订单量达标","condition":"1500 > 1000","childTaskIdList":[1024,1025]}]
     *
     * 边界：params 为空、或未配置 amount → 原样返回，占位符 #amount 保留
     * </pre>
     *
     * @param sql     原始分支配置（JSON，来自 schedule_task_shade.sql_text）
     * @param params  运行参数（任务自定义参数 + 系统参数）
     * @param cycTime 调度时间（周期调度/补数据的实例周期）
     * @return 替换后的分支配置
     */
    public String readyForTaskStartTrigger(String sql, List<ScheduleTaskParamShade> params, String cycTime) {
        if (StringUtils.isBlank(sql) || CollectionUtils.isEmpty(params)) {
            return sql;
        }
        Map<String, String> valueMap = params.stream()
                .filter(p -> StringUtils.isNotBlank(p.getParamName()))
                .collect(Collectors.toMap(
                        ScheduleTaskParamShade::getParamName,
                        p -> JobParamReplace.convertParam(p.getType(), p.getParamName(), p.getParamCommand(),
                                cycTime, p.getTaskId()),
                        (a, b) -> b));

        // 替换 #param
        Matcher hashMatcher = Pattern.compile("#([A-Za-z0-9_.]+)").matcher(sql);
        StringBuffer hashResult = new StringBuffer();
        while (hashMatcher.find()) {
            String value = valueMap.get(hashMatcher.group(1));
            hashMatcher.appendReplacement(hashResult,
                    Matcher.quoteReplacement(value != null ? value : hashMatcher.group(0)));
        }
        hashMatcher.appendTail(hashResult);

        // 兼容 ${param}
        Matcher dollarMatcher = Pattern.compile("\\$\\{([A-Za-z0-9_.]+)}").matcher(hashResult.toString());
        StringBuffer dollarResult = new StringBuffer();
        while (dollarMatcher.find()) {
            String value = valueMap.get(dollarMatcher.group(1));
            dollarMatcher.appendReplacement(dollarResult,
                    Matcher.quoteReplacement(value != null ? value : dollarMatcher.group(0)));
        }
        dollarMatcher.appendTail(dollarResult);
        return dollarResult.toString();
    }

    /**
     * 处理条件分支任务
     *
     * <p>流程：解析分支 JSON → 逐条求值（handleCondition）→ 汇总命中分支的下游 taskId 与判定日志
     * → 交由 {@link #handleSubJob} 处置自身状态与下游子树。
     * 任何异常（JSON 非法、求值抛错等）都会将实例置为 FAILED 并记录日志。
     *
     * <p>场景示例（conditionJson，即参数替换后的 sql_text）：
     * <pre>
     * [
     *   {"name":"订单量达标","condition":"1500 > 1000","childTaskIdList":[1024,1025],"remark":"大促走实时链路"},
     *   {"name":"兜底","condition":"true","childTaskIdList":[1030],"remark":"默认离线兜底"}
     * ]
     * → 「订单量达标」命中（1500 > 1000 = true），收集 taskId {1024,1025}
     * → 「兜底」命中（true 恒成立），收集 taskId {1030}
     * → canRunChildTaskIds = {1024,1025,1030}
     *
     * 边界：conditionJson 为空字符串/null → 实例置 FAILED
     * </pre>
     *
     * @param conditionJson 条件分支任务 json
     * @param jobId         jobId
     */
    public void handleConditionTask(String conditionJson, String jobId) {
        if (StringUtils.isBlank(conditionJson)) {
            updateStatusAndLog(jobId, TaskStatus.FAILED.getStatus(), "afferent condition json is empty");
            return;
        }
        try {
            List<ConditionBranchDTO> conditionList = JSON.parseArray(conditionJson, ConditionBranchDTO.class);
            Set<Long> canRunChildTaskIds = Sets.newHashSet();
            StringBuilder logInfo = new StringBuilder();
            for (ConditionBranchDTO conditionBranchDTO : conditionList) {
                ConditionResult conditionResult = handleCondition(conditionBranchDTO);
                logInfo.append(String.format(INFO_FORMAT, conditionBranchDTO.getName(), conditionResult.isResult()));
                if (conditionResult.isResult()) {
                    // 符合条件分支的任务
                    if (CollectionUtils.isNotEmpty(conditionBranchDTO.getChildTaskIdList())) {
                        canRunChildTaskIds.addAll(conditionBranchDTO.getChildTaskIdList());
                    }
                } else {
                    logInfo.append(String.format(ERROR_FORMAT, conditionResult.getMsg()));
                }
                logInfo.append("\n");
            }
            handleSubJob(jobId, canRunChildTaskIds, logInfo);
        } catch (Throwable e) {
            // 推送错误日志并更新任务状态
            updateStatusAndLog(jobId, TaskStatus.FAILED.getStatus(), e.getMessage());
        }
    }

    /**
     * 1. 如果当前条件分支任务同一周期内无下游任务, 则当前任务状态变更为已完成
     * 2. 如果当前条件分支任务同一周期内有下游任务但全部未命中, 则当前任务和下游所有任务状态变更为自动取消
     * 3. 只要有一个分支条件符合, 则该分支挂载的下游任务就会执行, 不符合的下游任务状态变更为自动取消
     *
     * <p>流程：取同周期第一层下游实例 → taskId/jobId 映射 → 第一层减去命中集合得到待取消实例
     * → cancelChildTask 级联取消 → 依据「第一层是否全未命中」决定自身 FINISHED / AUTOCANCELED。
     *
     * <p>场景示例（同周期第一层下游实例对应 taskId = {1024,1025,1030}）：
     * <pre>
     * 场景一：canRunChildTaskIds = {1024,1025,1030}（全命中）
     *   → 自身 FINISHED，无子树取消
     * 场景二：canRunChildTaskIds = {1024}（部分命中）
     *   → 自身 FINISHED；1025、1030 及其同周期下游整棵子树 AUTOCANCELED（带日志指纹）
     * 场景三：canRunChildTaskIds = {}（全部未命中）
     *   → 自身 AUTOCANCELED；第一层全部下游子树 AUTOCANCELED
     * </pre>
     *
     * @param jobId              jobId
     * @param canRunChildTaskIds 可以运行的子任务 taskId 集合
     * @param logInfo            日志收集器
     */
    private void handleSubJob(String jobId, Set<Long> canRunChildTaskIds, StringBuilder logInfo) {
        // 获取同一周期当前 job 下游的第一层 job
        Map<String, String> nextJobMap = scheduleJobService.getAllChildJobWithSameDayByForkJoin(jobId, true);
        if (MapUtils.isEmpty(nextJobMap)) {
            // 更新状态为已完成, 原因为没有下游任务
            updateStatusAndLog(jobId, TaskStatus.FINISHED.getStatus(), logInfo.toString());
            return;
        }
        Map<Long, String> taskIdJobIdMap = scheduleJobService.getTaskIdJobIdMap(
                Lists.newArrayList(nextJobMap.keySet()), Deleted.NORMAL.getStatus());
        // 所有子任务 taskId 集合, 记录可以运行的子任务 taskId
        Set<Long> allChildTaskIds = taskIdJobIdMap.keySet();
        // 计算不符合分支条件的任务列表, 去除所有可运行的任务, 不可运行的任务状态设置为自动取消并记录取消原因
        Set<Long> cancelChildTasks = Sets.newHashSet(allChildTaskIds);
        cancelChildTasks.removeAll(canRunChildTaskIds);
        List<String> cancelJobIds = cancelChildTasks.stream()
                .map(taskIdJobIdMap::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        cancelChildTask(cancelJobIds, jobId);
        // 如果全部都不符合则当前任务状态设置为自动取消, 判断条件：总子任务数量和不可运行的任务数量相等
        if (allChildTaskIds.size() == cancelChildTasks.size()) {
            logInfo.append("分支条件全部未命中, 任务变更为自动取消状态\n")
                    .append(ScheduleJobService.CONDITION_AUTO_CANCEL_KEY);
            updateStatusAndLog(jobId, TaskStatus.AUTOCANCELED.getStatus(), logInfo.toString());
        } else {
            updateStatusAndLog(jobId, TaskStatus.FINISHED.getStatus(), logInfo.toString());
        }
    }

    /**
     * 取消子任务及下游所有子任务
     *
     * <p>级联流程：对每个第一层未命中实例调用 getAllChildJobWithSameDayByForkJoin(job, false)
     * 递归展开同周期全部下游子树，合并去重后统一置 AUTOCANCELED 并写入日志指纹。
     *
     * <p>场景示例：
     * <pre>
     * 未命中第一层实例 taskId=1025 的下游链为 1025 → 1026 → 1027
     * → cancelChildJobIds = [job(1025)]
     * → allCancelJobIds  = {job(1025), job(1026), job(1027)}   // 整棵子树一并跳过
     * </pre>
     *
     * @param cancelChildJobIds 待取消的任务 jobId 集合
     * @param jobId             条件分支任务实例 id
     */
    private void cancelChildTask(List<String> cancelChildJobIds, String jobId) {
        if (CollectionUtils.isEmpty(cancelChildJobIds)) {
            LOGGER.info("The sub jobs are all comply, condition branch jobId: {}", jobId);
            return;
        }
        // 所有待取消的任务 jobId
        Set<String> allCancelJobIds = Sets.newHashSet(cancelChildJobIds);
        cancelChildJobIds.forEach(job -> {
            Map<String, String> jobIdMap = scheduleJobService.getAllChildJobWithSameDayByForkJoin(job, false);
            if (MapUtils.isNotEmpty(jobIdMap)) {
                allCancelJobIds.addAll(jobIdMap.keySet());
            }
        });
        LOGGER.info("The {} jobs are cancelled because conditional branch is not satisfied, condition branch jobId: {}",
                String.join(",", allCancelJobIds), jobId);
        // 更新实例状态为自动取消
        updateCancelConditionJobsStatus(jobId, Lists.newArrayList(allCancelJobIds));
    }

    /**
     * 批量置自动取消，并写入「条件分支未命中」日志指纹
     *
     * <p>日志指纹（CONDITION_AUTO_CANCEL_KEY）是后续收敛与闸口识别的唯一依据：
     * WorkFlowSubmitInterceptor 收敛时忽略带指纹的 AUTOCANCELED（工作流仍判 FINISHED）；
     * JobUpStreamSubmitInterceptor 遇到同工作流带指纹的父实例时级联置子实例 AUTOCANCELED（安全网）。
     *
     * <p>场景示例（日志落 schedule_job_expand.log_info）：
     * <pre>
     * 依赖链路中存在条件分支任务未满足, 任务自动取消, jobId：[job_xxx]
     * </pre>
     *
     * @param jobId           条件分支任务实例 id
     * @param allCancelJobIds 待取消的实例 id
     * @return 处理数量
     */
    public Integer updateCancelConditionJobsStatus(String jobId, List<String> allCancelJobIds) {
        int count = 0;
        for (String cancelJobId : allCancelJobIds) {
            scheduleJobService.updateStatusAndLogInfoById(cancelJobId, TaskStatus.AUTOCANCELED.getStatus(),
                    jobId == null ? CONDITION_AUTO_CANCEL_KEY
                            : String.format(CONDITION_AUTO_CANCEL_KEY + ", jobId：[%s]", jobId));
            count++;
        }
        return count;
    }

    /**
     * 处理单个条件分支, 参数替换在调用前完成, 此处不再进行参数处理
     *
     * <p>求值顺序：condition 为空 → 失败；仍含 #param 占位符（缺失参数）→ 失败；
     * SpEL 求值为 true → 命中；求值为 false / 抛异常 → 未命中。
     *
     * <p>场景示例（输入为参数替换后的 condition）：
     * <pre>
     * "1500 > 1000"    → success  （数值比较命中）
     * "true"           → success  （兜底分支恒命中）
     * "800 > 1000"     → failed, msg: conditions not met, real execute condition: 800 > 1000
     * "#amount > 1000" → failed, msg: conditions not met, missing params: amount, ...（占位符未被替换）
     * "amount > 1000"  → failed（SpEL 无法解析, 捕获求值异常）
     * </pre>
     *
     * @param conditionBranchDTO 分支条件
     */
    private ConditionResult handleCondition(ConditionBranchDTO conditionBranchDTO) {
        if (StringUtils.isEmpty(conditionBranchDTO.getCondition())) {
            return ConditionResult.failed("condition is empty");
        }
        String condition = conditionBranchDTO.getCondition();
        Set<String> missingParams = findMissingParams(condition);
        if (!missingParams.isEmpty()) {
            return ConditionResult.failed(String.format(MISSING_PARAM_LOG_FORMAT,
                    String.join(",", missingParams), condition));
        }
        try {
            Boolean value = EXPRESSION_PARSER.parseExpression(condition).getValue(CONTEXT, Boolean.class);
            if (Boolean.TRUE.equals(value)) {
                return ConditionResult.success();
            }
            return ConditionResult.failed(String.format(CONDITION_NOT_MATCH_LOG_FORMAT, condition));
        } catch (Throwable e) {
            return ConditionResult.failed(
                    String.format("real execute condition el: %s,", condition) + e.getMessage());
        }
    }

    /**
     * 扫描条件表达式中未被替换的 #param 占位符
     *
     * <p>示例："#amount > 1000 and #rate > 0.9" → ["amount", "rate"]
     *
     * @param condition 分支条件（参数替换后）
     * @return 缺失参数名集合
     */
    private Set<String> findMissingParams(String condition) {
        Set<String> missingParams = new LinkedHashSet<>();
        Matcher matcher = CONDITION_PARAM_PATTERN.matcher(condition);
        while (matcher.find()) {
            missingParams.add(matcher.group(1));
        }
        return missingParams;
    }

    /**
     * 更新任务状态和日志
     */
    private void updateStatusAndLog(String jobId, Integer status, String log) {
        scheduleJobService.updateStatusAndLogInfoById(jobId, status, log);
    }
}
