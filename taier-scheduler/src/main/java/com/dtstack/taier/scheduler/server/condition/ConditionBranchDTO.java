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

import java.util.List;

/**
 * 条件分支配置
 */
public class ConditionBranchDTO {

    /**
     * 条件分支名称
     */
    private String name;

    /**
     * 分支条件
     */
    private String condition;

    /**
     * 满足条件的子任务列表
     */
    private List<Long> childTaskIdList;

    /**
     * 条件说明
     */
    private String remark;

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

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }
}
