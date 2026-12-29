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

package com.dtstack.taier.flink.info.resource;

import com.dtstack.taier.pluginapi.pojo.JudgeResult;
import com.dtstack.taier.pluginapi.util.MathUtil;
import com.dtstack.taier.pluginapi.JobClient;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.dtstack.taier.flink.util.FlinkUtil;
import com.dtstack.taier.base.resource.AbstractYarnResourceInfo;
import com.google.common.collect.Lists;
import org.apache.flink.configuration.JobManagerOptions;
import org.apache.flink.configuration.MemorySize;
import org.apache.flink.configuration.TaskManagerOptions;
import org.apache.hadoop.yarn.client.api.YarnClient;

import java.util.List;
import java.util.Properties;

/**
 * PerJob 模式的提交前资源校验：先看队列余量，再按任务实际申请的 JM/TM 规格判断能否容纳
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class FlinkPerJobResourceInfo extends AbstractYarnResourceInfo {

    /** jobManager 内存（MB），下界为插件规定的最小值 */
    public int jobManagerMemoryMb = ConfigConstant.MIN_JM_MEMORY;
    /** 单个 taskManager 内存（MB） */
    public int taskManagerMemoryMb = ConfigConstant.MIN_JM_MEMORY;
    /** taskManager 个数，由并行度与每台 slot 数推算 */
    public int numberTaskManagers = 1;
    /** 每个 taskManager 的 slot 数 */
    public int slotsPerTaskManager = 1;

    private final YarnClient yarnClient;
    private final String queueName;
    /** 队列可接受的待提交任务数，超出则认为队列拥堵 */
    private final int yarnAccepterTaskNumber;
    /** 集群维度的默认资源参数，任务未指定时以此兜底 */
    private final Properties envProperties;

    private FlinkPerJobResourceInfo(YarnClient yarnClient, String queueName, int yarnAccepterTaskNumber, Properties envProperties) {
        this.yarnClient = yarnClient;
        this.queueName = queueName;
        this.yarnAccepterTaskNumber = yarnAccepterTaskNumber;
        this.envProperties = envProperties;
    }

    @Override
    public JudgeResult judgeSlots(JobClient jobClient) {
        return judgePerJobResource(jobClient);
    }

    /** 队列已无余量时提前返回，避免无意义的规格计算 */
    private JudgeResult judgePerJobResource(JobClient jobClient) {
        JudgeResult jr = getYarnSlots(yarnClient, queueName, yarnAccepterTaskNumber);
        if (!jr.available()) {
            return jr;
        }

        // 队列有空间后再按任务规格核算，规格取任务自身配置、缺省用集群默认值
        setTaskResourceInfo(jobClient);

        List<InstanceInfo> instanceInfos = Lists.newArrayList(
                //作为启动 am 和 jobManager
                InstanceInfo.newRecord(1, 1, jobManagerMemoryMb),
                InstanceInfo.newRecord(numberTaskManagers, slotsPerTaskManager, taskManagerMemoryMb));

        return judgeYarnResource(instanceInfos);
    }

    /**
     * set jobManagerMemoryMb、jobManagerMemoryMb,slotsPerTaskManager,numberTaskManagers from job properties.
     * if job properties is not set, use environment properties.
     */
    private void setTaskResourceInfo(JobClient jobClient) {
        Properties properties = jobClient.getConfProperties();
        if(properties != null){
            int parallelism = Math.max(FlinkUtil.getEnvParallelism(properties), FlinkUtil.getJobParallelism(properties));
            // 每台 TM 承载 slotsPerTaskManager 个并行子任务，向上取整保证 slot 足够
            numberTaskManagers = parallelism % slotsPerTaskManager == 0 ?
                    parallelism / slotsPerTaskManager :
                    parallelism / slotsPerTaskManager + 1;

            // slot 数与内存均以任务配置优先，任务未指定时回退到集群默认值
            if (properties.containsKey(TaskManagerOptions.NUM_TASK_SLOTS.key())) {
                slotsPerTaskManager = MathUtil.getIntegerVal(properties.get(TaskManagerOptions.NUM_TASK_SLOTS.key()));
            }else{
                slotsPerTaskManager = MathUtil.getIntegerVal(envProperties.get(TaskManagerOptions.NUM_TASK_SLOTS.key()));
            }

            if (properties.containsKey(JobManagerOptions.TOTAL_PROCESS_MEMORY.key())) {
                jobManagerMemoryMb = MemorySize.parse(properties.getProperty(JobManagerOptions.TOTAL_PROCESS_MEMORY.key())).getMebiBytes();
            }else{
                jobManagerMemoryMb = MemorySize.parse(envProperties.getProperty(JobManagerOptions.TOTAL_PROCESS_MEMORY.key())).getMebiBytes();
            }
            // 低于下限时按下限计算，避免校验通过但集群实际起不来
            jobManagerMemoryMb = Math.max(jobManagerMemoryMb, ConfigConstant.MIN_JM_MEMORY);

            if (properties.containsKey(TaskManagerOptions.TOTAL_PROCESS_MEMORY.key())) {
                taskManagerMemoryMb = MemorySize.parse(properties.getProperty(TaskManagerOptions.TOTAL_PROCESS_MEMORY.key())).getMebiBytes();
            }else{
                taskManagerMemoryMb = MemorySize.parse(envProperties.getProperty(TaskManagerOptions.TOTAL_PROCESS_MEMORY.key())).getMebiBytes();
            }
            // 同上，TM 内存下限兜底
            taskManagerMemoryMb = Math.max(taskManagerMemoryMb, ConfigConstant.MIN_TM_MEMORY);
        }
    }

    /** 构造参数较多且部分可为空，用构造器避免调用方顺序出错 */
    public static FlinkPerJobResourceInfoBuilder FlinkPerJobResourceInfoBuilder() {
        return new FlinkPerJobResourceInfoBuilder();
    }

    public static class FlinkPerJobResourceInfoBuilder {
        private YarnClient yarnClient;
        private String queueName;
        private Integer yarnAccepterTaskNumber;
        private Properties envProperties;

        public FlinkPerJobResourceInfoBuilder withYarnClient(YarnClient yarnClient) {
            this.yarnClient = yarnClient;
            return this;
        }

        public FlinkPerJobResourceInfoBuilder withQueueName(String queueName) {
            this.queueName = queueName;
            return this;
        }

        public FlinkPerJobResourceInfoBuilder withYarnAccepterTaskNumber(Integer yarnAccepterTaskNumber) {
            this.yarnAccepterTaskNumber = yarnAccepterTaskNumber;
            return this;
        }

        public FlinkPerJobResourceInfoBuilder withProperties(Properties envProperties) {
            this.envProperties = envProperties;
            return this;
        }

        public FlinkPerJobResourceInfo build() {
            return new FlinkPerJobResourceInfo(yarnClient, queueName, yarnAccepterTaskNumber, envProperties);
        }
    }

}
