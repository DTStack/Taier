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

package com.dtstack.taier.flink.session.check;


import com.dtstack.taier.flink.base.enums.SessionState;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * session 健康状态与提交失败次数的共享视图，供提交链路与监控线程读写
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class SessionHealthInfo {

    /**
     * session 是否健康运行
     */
    private volatile SessionState sessionState = SessionState.UNHEALTHY;

    /** 连续提交失败次数，达到阈值时提前触发健康探测 */
    private AtomicInteger submitErrorCount = new AtomicInteger(0);

    /** 最近一次恢复健康的时间，便于判断状态是否长时间未刷新 */
    private volatile long lastResetTIme;

    /** 对外只暴露布尔值，避免上层依赖具体枚举 */
    public boolean getSessionState() {
        return sessionState.getState();
    }

    public int getSubmitErrorCount() {
        return submitErrorCount.get();
    }

    public long getLastResetTIme() {
        return lastResetTIme;
    }

    /** 提交失败时累加，供探测频率控制使用 */
    public int incrSubmitError() {
        return submitErrorCount.incrementAndGet();
    }

    /** 标记不健康后，提交会被拒绝以等待集群恢复 */
    public void unHealthy() {
        this.sessionState = SessionState.UNHEALTHY;
    }

    /** 恢复健康时重置失败计数与时间戳，保证下一轮探测从干净状态开始 */
    public void healthy() {
        this.sessionState = SessionState.HEALTHY;
        this.lastResetTIme = System.currentTimeMillis();
        this.submitErrorCount.set(0);
    }

}

