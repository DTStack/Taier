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

import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleJobExpand;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证条件分支自动取消的日志指纹判定
 */
public class ScheduleJobServiceConditionTest {

    private ScheduleJobService scheduleJobService;

    private ScheduleJobExpandService scheduleJobExpandService;

    @Before
    public void setUp() {
        scheduleJobService = new ScheduleJobService();
        scheduleJobExpandService = mock(ScheduleJobExpandService.class);
        ReflectionTestUtils.setField(scheduleJobService, "scheduleJobExpandService", scheduleJobExpandService);
    }

    private ScheduleJob job(String jobId) {
        ScheduleJob scheduleJob = new ScheduleJob();
        scheduleJob.setJobId(jobId);
        return scheduleJob;
    }

    @Test
    public void testAutoCancelByConditionTrue() {
        ScheduleJobExpand expand = new ScheduleJobExpand();
        expand.setLogInfo(ScheduleJobService.CONDITION_AUTO_CANCEL_KEY + ", jobId：[jobId]");
        when(scheduleJobExpandService.getByJobId("jobId")).thenReturn(expand);

        Assert.assertTrue(scheduleJobService.isAutoCancelByCondition(job("jobId")));
    }

    @Test
    public void testAutoCancelByConditionFalseForManualCancel() {
        ScheduleJobExpand expand = new ScheduleJobExpand();
        expand.setLogInfo("用户手动取消");
        when(scheduleJobExpandService.getByJobId("jobId")).thenReturn(expand);

        Assert.assertFalse(scheduleJobService.isAutoCancelByCondition(job("jobId")));
    }

    @Test
    public void testAutoCancelByConditionFalseForNullExpand() {
        when(scheduleJobExpandService.getByJobId("jobId")).thenReturn(null);
        Assert.assertFalse(scheduleJobService.isAutoCancelByCondition(job("jobId")));
    }
}
