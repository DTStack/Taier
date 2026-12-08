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

package com.dtstack.taier.develop.cron;

import com.dtstack.taier.pluginapi.leader.LeaderNode;
import com.dtstack.taier.scheduler.service.ScheduleChainParamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

@Component
public class ChainParamClearCron {

    private static final Logger LOGGER = LoggerFactory.getLogger(ChainParamClearCron.class);
    private static final String LOCK_PATH = "ChainParamOutputClear";

    private final ScheduleChainParamService chainParamService;

    @Value("${temp.job.output.param.retainInDay:2}")
    private int tempRetainDays;

    @Value("${job.chain.output.history.retainInDay:396}")
    private int historyRetainDays;

    public ChainParamClearCron(ScheduleChainParamService chainParamService) {
        this.chainParamService = chainParamService;
    }

    @Scheduled(initialDelay = 60000L, fixedDelayString = "${temp.job.output.param.clean.delay:172800000}")
    public void clearTemporary() {
        clear(true, tempRetainDays);
    }

    @Scheduled(cron = "${job.chain.output.history.clean.cron:0 30 2 * * ?}")
    public void clearHistory() {
        clear(false, historyRetainDays);
    }

    private void clear(boolean temporary, int retainDays) {
        if (retainDays <= 0 || !LeaderNode.getInstance().tryLock(LOCK_PATH, 1000, TimeUnit.MILLISECONDS)) {
            return;
        }
        try {
            LocalDateTime cutoff = LocalDateTime.now().minusDays(retainDays);
            long id = 0L;
            do {
                id = chainParamService.cleanExpiredOutputs(id, cutoff, temporary);
            } while (id >= 0);
        } catch (Exception e) {
            LOGGER.warn("清理链路参数输出失败，临时运行：{}", temporary, e);
        } finally {
            LeaderNode.getInstance().release(LOCK_PATH);
        }
    }
}
