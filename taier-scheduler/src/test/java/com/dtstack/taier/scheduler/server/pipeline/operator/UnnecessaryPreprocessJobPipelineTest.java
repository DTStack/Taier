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

package com.dtstack.taier.scheduler.server.pipeline.operator;

import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleTaskShade;
import com.dtstack.taier.scheduler.server.condition.ConditionBranchJobStartTrigger;
import com.dtstack.taier.scheduler.server.pipeline.IPipeline;
import com.google.common.collect.Lists;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.Matchers.anyList;
import static org.mockito.Matchers.anyString;
import static org.mockito.Matchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证条件分支在 pipeline 中的路由：取 shade.sqlText 与运行参数交执行器处理
 */
public class UnnecessaryPreprocessJobPipelineTest {

    private UnnecessaryPreprocessJobPipeline pipeline;

    private ConditionBranchJobStartTrigger trigger;

    @Before
    public void setUp() {
        pipeline = new UnnecessaryPreprocessJobPipeline();
        trigger = mock(ConditionBranchJobStartTrigger.class);
        ReflectionTestUtils.setField(pipeline, "conditionBranchJobStartTrigger", trigger);
    }

    @Test
    public void testIsMatchConditionBranch() {
        Assert.assertTrue(pipeline.isMatch(EScheduleJobType.CONDITION_BRANCH.getType()));
        Assert.assertTrue(pipeline.isMatch(EScheduleJobType.VIRTUAL.getType()));
        Assert.assertTrue(pipeline.isMatch(EScheduleJobType.WORK_FLOW.getType()));
        Assert.assertFalse(pipeline.isMatch(EScheduleJobType.SHELL.getType()));
    }

    @Test
    public void testConditionBranchRouteToTrigger() throws Exception {
        String sqlText = "[{\"name\":\"A\",\"condition\":\"1 > 0\",\"childTaskIdList\":[1]}]";
        ScheduleJob job = new ScheduleJob();
        job.setJobId("jobCondition");
        job.setTaskType(EScheduleJobType.CONDITION_BRANCH.getType());
        job.setCycTime("20240101000000");

        ScheduleTaskShade shade = new ScheduleTaskShade();
        shade.setTaskId(1L);
        shade.setSqlText(sqlText);

        when(trigger.readyForTaskStartTrigger(anyString(), anyList(), anyString())).thenReturn("replacedSql");

        Map<String, Object> actionParam = new HashMap<>();
        Map<String, Object> pipelineParam = new HashMap<>();
        pipelineParam.put(IPipeline.AbstractPipeline.scheduleJobKey, job);
        pipelineParam.put(IPipeline.AbstractPipeline.taskShadeKey, shade);
        pipelineParam.put(IPipeline.AbstractPipeline.taskParamsToReplaceKey, Lists.newArrayList());

        pipeline.pipeline(actionParam, pipelineParam);

        verify(trigger).readyForTaskStartTrigger(eq(sqlText), anyList(), eq("20240101000000"));
        verify(trigger).handleConditionTask(eq("replacedSql"), eq("jobCondition"));
    }
}
