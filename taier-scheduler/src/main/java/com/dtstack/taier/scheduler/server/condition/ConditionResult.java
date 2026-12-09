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

/**
 * 单个分支的求值结果
 */
public class ConditionResult {

    private boolean result;

    private String msg;

    public static ConditionResult success() {
        ConditionResult conditionResult = new ConditionResult();
        conditionResult.setResult(true);
        return conditionResult;
    }

    public static ConditionResult failed(String msg) {
        ConditionResult conditionResult = new ConditionResult();
        conditionResult.setResult(false);
        conditionResult.setMsg(msg);
        return conditionResult;
    }

    public boolean isResult() {
        return result;
    }

    public void setResult(boolean result) {
        this.result = result;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }
}
