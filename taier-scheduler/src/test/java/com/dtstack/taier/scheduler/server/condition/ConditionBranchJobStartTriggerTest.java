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

import com.dtstack.taier.common.enums.Deleted;
import com.dtstack.taier.dao.dto.ScheduleTaskParamShade;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import com.dtstack.taier.scheduler.service.ScheduleJobService;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.mockito.Matchers.anyBoolean;
import static org.mockito.Matchers.anyInt;
import static org.mockito.Matchers.anyList;
import static org.mockito.Matchers.anyString;
import static org.mockito.Matchers.contains;
import static org.mockito.Matchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 条件分支执行器核心逻辑测试
 */
public class ConditionBranchJobStartTriggerTest {

    private ConditionBranchJobStartTrigger trigger;

    private ScheduleJobService scheduleJobService;

    private static final String JOB_ID = "conditionJob";

    @Before
    public void setUp() {
        trigger = new ConditionBranchJobStartTrigger();
        scheduleJobService = mock(ScheduleJobService.class);
        ReflectionTestUtils.setField(trigger, "scheduleJobService", scheduleJobService);
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(anyString(), anyBoolean())).thenReturn(null);
    }

    /**
     * 部分命中：命中的下游放行，未命中的下游置自动取消，自身置完成
     */
    @Test
    public void testPartialMatch() {
        Map<String, String> nextJobs = Maps.newHashMap();
        nextJobs.put("jobA", "20240101000000");
        nextJobs.put("jobB", "20240101000000");
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(JOB_ID, true)).thenReturn(nextJobs);

        Map<Long, String> taskIdJobIdMap = Maps.newHashMap();
        taskIdJobIdMap.put(101L, "jobA");
        taskIdJobIdMap.put(102L, "jobB");
        when(scheduleJobService.getTaskIdJobIdMap(anyList(), anyInt())).thenReturn(taskIdJobIdMap);

        String json = "[{\"name\":\"A\",\"condition\":\"1 > 0\",\"childTaskIdList\":[101]},"
                + "{\"name\":\"B\",\"condition\":\"1 < 0\",\"childTaskIdList\":[102]}]";

        trigger.handleConditionTask(json, JOB_ID);

        // 未命中的 jobB 被置为自动取消
        verify(scheduleJobService).updateStatusAndLogInfoById(eq("jobB"),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
        // 命中的 jobA 不被取消
        verify(scheduleJobService, never()).updateStatusAndLogInfoById(eq("jobA"),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
        // 自身完成
        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.FINISHED.getStatus()), anyString());
    }

    /**
     * 全部未命中：下游置自动取消，自身也置自动取消
     */
    @Test
    public void testAllNotMatch() {
        Map<String, String> nextJobs = Maps.newHashMap();
        nextJobs.put("jobA", "20240101000000");
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(JOB_ID, true)).thenReturn(nextJobs);

        Map<Long, String> taskIdJobIdMap = Maps.newHashMap();
        taskIdJobIdMap.put(101L, "jobA");
        when(scheduleJobService.getTaskIdJobIdMap(anyList(), anyInt())).thenReturn(taskIdJobIdMap);

        String json = "[{\"name\":\"A\",\"condition\":\"1 > 2\",\"childTaskIdList\":[101]}]";

        trigger.handleConditionTask(json, JOB_ID);

        verify(scheduleJobService).updateStatusAndLogInfoById(eq("jobA"),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.AUTOCANCELED.getStatus()), contains(ScheduleJobService.CONDITION_AUTO_CANCEL_KEY));
    }

    /**
     * 无下游：自身直接完成
     */
    @Test
    public void testNoChild() {
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(JOB_ID, true)).thenReturn(Maps.newHashMap());

        String json = "[{\"name\":\"A\",\"condition\":\"1 > 0\",\"childTaskIdList\":[101]}]";
        trigger.handleConditionTask(json, JOB_ID);

        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.FINISHED.getStatus()), anyString());
    }

    /**
     * 缺参：分支判未命中，不抛异常
     */
    @Test
    public void testMissingParam() {
        Map<String, String> nextJobs = Maps.newHashMap();
        nextJobs.put("jobA", "20240101000000");
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(JOB_ID, true)).thenReturn(nextJobs);

        Map<Long, String> taskIdJobIdMap = Maps.newHashMap();
        taskIdJobIdMap.put(101L, "jobA");
        when(scheduleJobService.getTaskIdJobIdMap(anyList(), anyInt())).thenReturn(taskIdJobIdMap);

        String json = "[{\"name\":\"A\",\"condition\":\"#missing > 1\",\"childTaskIdList\":[101]}]";
        trigger.handleConditionTask(json, JOB_ID);

        verify(scheduleJobService).updateStatusAndLogInfoById(eq("jobA"),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
    }

    /**
     * 参数替换后命中
     */
    @Test
    public void testParamReplaceAndMatch() {
        Map<String, String> nextJobs = Maps.newHashMap();
        nextJobs.put("jobA", "20240101000000");
        when(scheduleJobService.getAllChildJobWithSameDayByForkJoin(JOB_ID, true)).thenReturn(nextJobs);

        Map<Long, String> taskIdJobIdMap = Maps.newHashMap();
        taskIdJobIdMap.put(101L, "jobA");
        when(scheduleJobService.getTaskIdJobIdMap(anyList(), anyInt())).thenReturn(taskIdJobIdMap);

        String json = "[{\"name\":\"A\",\"condition\":\"#amount > 1000\",\"childTaskIdList\":[101]}]";

        ScheduleTaskParamShade amount = new ScheduleTaskParamShade();
        amount.setParamName("amount");
        amount.setType(1);
        amount.setParamCommand("2000");
        List<ScheduleTaskParamShade> params = Lists.newArrayList(amount);

        String replaced = trigger.readyForTaskStartTrigger(json, params, "20240101000000");
        trigger.handleConditionTask(replaced, JOB_ID);

        // 命中，jobA 不被取消，自身完成
        verify(scheduleJobService, never()).updateStatusAndLogInfoById(eq("jobA"),
                eq(TaskStatus.AUTOCANCELED.getStatus()), anyString());
        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.FINISHED.getStatus()), anyString());
    }

    /**
     * 空配置：置失败
     */
    @Test
    public void testEmptyConfig() {
        trigger.handleConditionTask("", JOB_ID);
        verify(scheduleJobService).updateStatusAndLogInfoById(eq(JOB_ID),
                eq(TaskStatus.FAILED.getStatus()), anyString());
    }
}
