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

package com.dtstack.taier.develop.dto.devlop;

import java.io.Serializable;
import java.util.List;

/**
 * 条件分支 sqlText 配置
 */
public class ConditionBranchSqltextDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String name;

    private String condition;

    private List<Long> childTaskIdList;

    private Long taskId;

    private List<String> childTaskNames;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCondition() {
        return condition;
    }

    public void setCondition(String condition) {
        this.condition = condition;
    }

    public List<Long> getChildTaskIdList() {
        return childTaskIdList;
    }

    public void setChildTaskIdList(List<Long> childTaskIdList) {
        this.childTaskIdList = childTaskIdList;
    }

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(Long taskId) {
        this.taskId = taskId;
    }

    public List<String> getChildTaskNames() {
        return childTaskNames;
    }

    public void setChildTaskNames(List<String> childTaskNames) {
        this.childTaskNames = childTaskNames;
    }
}
