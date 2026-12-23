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

import java.util.concurrent.atomic.AtomicLong;

/**
 * session 健康探测的频率控制：决定何时真正提交探测作业，避免每次提交都做一次重检查
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class SessionCheckInfo {

    /**
     * interval of check.
     * unit: second
     */
    public int checkSubmitJobGraphInterval;


    /** 提交次数计数器，与间隔取模决定本轮是否需要探测 */
    public AtomicLong checkSubmitJobGraph = new AtomicLong(0);

    /**
     * health info of session.
     */
    public SessionHealthInfo sessionHealthInfo;

    public SessionCheckInfo(int checkSubmitJobGraphInterval, SessionHealthInfo sessionHealthInfo) {
        this.checkSubmitJobGraphInterval = checkSubmitJobGraphInterval;
        this.sessionHealthInfo = sessionHealthInfo;
    }

    /**
     * 1: 是否开启了check
     * 2: 是否满足interval条件
     * 3: submit error在interval时间内超过了指定次数
     *
     * @return
     */
    public boolean doCheck() {
        boolean checkRs = checkSubmitJobGraphInterval > 0 && (!sessionHealthInfo.getSessionState()
                || checkSubmitJobGraph.getAndIncrement() % checkSubmitJobGraphInterval == 0
                || sessionHealthInfo.getSubmitErrorCount() >= 3);
        return checkRs;
    }

}
