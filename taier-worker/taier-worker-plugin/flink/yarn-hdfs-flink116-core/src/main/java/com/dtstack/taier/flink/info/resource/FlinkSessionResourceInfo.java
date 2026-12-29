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
import com.dtstack.taier.base.resource.AbstractFlinkResourceInfo;
import com.dtstack.taier.flink.constant.ConfigConstant;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.codehaus.jackson.map.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Session 模式的提交前资源校验：把 JobManager 上报的 slot 使用情况折算成可用 slot 数再判断
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class FlinkSessionResourceInfo extends AbstractFlinkResourceInfo {

    private static final Logger logger = LoggerFactory.getLogger(FlinkSessionResourceInfo.class);

    /** 复用同一个解析器，避免每次校验都创建对象 */
    private final static ObjectMapper OBJ_MAPPER = new ObjectMapper();

    /**
     * true if flink mode is standalone
     */
    private final boolean standalone;


    public FlinkSessionResourceInfo(boolean standalone){
        this.standalone = standalone;
    }

    @Override
    public JudgeResult judgeSlots(JobClient jobClient) {
        return judgeSessionResource(jobClient);
    }

    /** 按任务类型取对应并行度：SQL 用 env 并行度，MR 用作业并行度 */
    private JudgeResult judgeSessionResource(JobClient jobClient) {
        int sqlEnvParallel = 1;
        int mrParallel = 1;

        if (jobClient.getConfProperties().containsKey(ConfigConstant.SQL_ENV_PARALLELISM)) {
            sqlEnvParallel = MathUtil.getIntegerVal(jobClient.getConfProperties().get(ConfigConstant.SQL_ENV_PARALLELISM));
        }

        if (jobClient.getConfProperties().containsKey(ConfigConstant.MR_JOB_PARALLELISM)) {
            mrParallel = MathUtil.getIntegerVal(jobClient.getConfProperties().get(ConfigConstant.MR_JOB_PARALLELISM));
        }

        return judgeFlinkSessionResource(sqlEnvParallel, mrParallel);
    }

    /**
     * 从 taskmanagers 接口返回中统计 slot；无 taskManager 时按配置的 slot 上限占位，
     * standalone 用实际空闲 slot，yarn session 用配置上限减已用量，与集群弹性扩容方式对齐
     */
    @SuppressWarnings("unchecked")
    public void getFlinkSessionSlots(String message, int flinkSessionSlotCount){
        if(StringUtils.isNotBlank(message)){
            try{
                Map<String, Object> taskManagerInfo = OBJ_MAPPER.readValue(message, Map.class);
                if(taskManagerInfo.containsKey("taskmanagers")){
                    List<Map<String, Object>> taskManagerList = (List<Map<String, Object>>) taskManagerInfo.get("taskmanagers");
                    // 尚无 TM 时无法真实统计，按配置上限当作全部可用，避免误判为不可提交
                    if (taskManagerList.size()==0){
                        this.addNodeResource(new NodeResourceDetail("1", flinkSessionSlotCount, flinkSessionSlotCount));
                    }else {
                        int totalUsedSlots = 0;
                        int totalFreeSlots = 0;
                        int totalSlotsNumber = 0;
                        for(Map<String, Object> tmp : taskManagerList){
                            int freeSlots = MapUtils.getIntValue(tmp,"freeSlots");
                            int slotsNumber = MapUtils.getIntValue(tmp, "slotsNumber");
                            // slotsNumber - freeSlots 即该 TM 上已被占用的 slot 数
                            totalUsedSlots += slotsNumber - freeSlots;
                            totalFreeSlots += freeSlots;
                            totalSlotsNumber += slotsNumber;
                        }
                        // standalone 的容量就是现有 TM 的物理 slot；yarn session 会弹性扩 TM，故用配置上限扣减已用量
                        if(standalone){
                            this.addNodeResource(new NodeResourceDetail("1", totalFreeSlots, totalSlotsNumber));
                        }else{
                            this.addNodeResource(new NodeResourceDetail("1", flinkSessionSlotCount - totalUsedSlots, flinkSessionSlotCount));
                        }
                    }
                }
            }catch (Exception e){
                logger.error("", e);
            }
        }
    }

}
