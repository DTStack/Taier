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

package com.dtstack.taier.flink;

import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.source.RichParallelSourceFunction;
import org.apache.flink.streaming.api.functions.source.SourceFunction;

/**
 * 有限时长运行的最小 Flink 用户作业，用于验证任务能否正常提交并运行到成功结束。
 *
 * <p>默认以 1 秒间隔输出 10 条记录，约 10 秒后作业自然结束。与长运行的
 * {@link Flink116E2EJarJob} 互补：本作业用于验证「运行成功」终态，长运行作业用于验证
 * 提交、状态查询、日志与取消链路。</p>
 */
public final class Flink116E2EFiniteJarJob {

    private static final int RECORD_COUNT = 10;
    private static final long INTERVAL_MS = 1000L;

    private Flink116E2EFiniteJarJob() {
    }

    public static void main(String[] args) throws Exception {
        StreamExecutionEnvironment environment = StreamExecutionEnvironment.getExecutionEnvironment();
        // 并行度 1 保证只输出 RECORD_COUNT 条记录，便于精确核对结果
        environment.setParallelism(1);
        environment
                .addSource(new FiniteSource(RECORD_COUNT, INTERVAL_MS))
                .print();
        environment.execute("flink116-e2e-finite-jar");
    }

    /** 有界数据源：输出固定条数后主动结束，不依赖 cancel 就能让作业正常终止。 */
    private static final class FiniteSource extends RichParallelSourceFunction<String> {

        private final int recordCount;
        private final long intervalMs;
        private volatile boolean running = true;

        private FiniteSource(int recordCount, long intervalMs) {
            this.recordCount = recordCount;
            this.intervalMs = intervalMs;
        }

        @Override
        public void run(SourceFunction.SourceContext<String> context) throws Exception {
            for (int i = 0; i < recordCount && running; i++) {
                context.collect("flink116-e2e-finite-" + i);
                Thread.sleep(intervalMs);
            }
        }

        @Override
        public void cancel() {
            running = false;
        }
    }
}
