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

package com.dtstack.taier.develop.service.develop.saver;

import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.dao.domain.Task;
import com.dtstack.taier.develop.dto.devlop.TaskResourceParam;
import com.dtstack.taier.pluginapi.enums.ComputeType;
import com.google.common.collect.Lists;
import org.apache.commons.lang.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 条件分支任务保存处理
 */
@Service
public class ConditionBranchTaskSaver extends AbstractTaskSaver {

    @Override
    public List<EScheduleJobType> support() {
        return Lists.newArrayList(EScheduleJobType.CONDITION_BRANCH);
    }

    @Override
    public TaskResourceParam beforeProcessing(TaskResourceParam taskResourceParam) {
        taskResourceParam.setComputeType(ComputeType.BATCH.getType());
        // 修改任务基本属性（目录、名称）时，禁止处理任务信息
        if (BooleanUtils.isTrue(taskResourceParam.getEditBaseInfo())
                && taskResourceParam.getId() != null
                && taskResourceParam.getId() > 0) {
            return taskResourceParam;
        }
        // 分支配置以 JSON 存储，空配置初始化为空数组
        if (StringUtils.isBlank(taskResourceParam.getSqlText())) {
            taskResourceParam.setSqlText("[]");
        }
        return taskResourceParam;
    }

    @Override
    public String processScheduleRunSqlText(Task task) {
        // 分支配置为 JSON，不做 SQL 格式化
        return task.getSqlText();
    }
}
