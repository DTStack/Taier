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

package com.dtstack.taier.flink.util;

import com.alibaba.fastjson.JSON;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.flink.info.LatencyMarkerInfo;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.apache.flink.api.java.tuple.Tuple2;
import org.apache.flink.runtime.jobgraph.JobEdge;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.jobgraph.JobVertex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 把 JobGraph 解析成前端展示 DAG 所需的节点与连线信息，
 * 解析失败时返回 null 而不影响任务提交结果
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class JobGraphBuildUtil {

    private static final Logger logger = LoggerFactory.getLogger(JobGraphBuildUtil.class);

    /** 遍历所有顶点生成前端拓扑，入边/出边用数据集 id 关联，保证图能连通 */
    public static String buildLatencyMarker(JobGraph jobGraph) {
        if(null == jobGraph){
            return null;
        }
        try {
            // 用有序 map，保证前端拿到的节点顺序与提交顺序一致
            Map<String, LatencyMarkerInfo> latencyMarker = Maps.newLinkedHashMap();

            List<JobVertex> jobVertices = Arrays.asList(jobGraph.getVerticesAsArray());
            // 反转顶点顺序，使 source 排在前、sink 排在后，符合 DAG 自上而下的展示习惯
            Collections.reverse(Arrays.asList(jobGraph.getVerticesAsArray()));

            jobVertices.forEach((JobVertex jobVertex) -> {

                List<String> subJobVertexNames = jobGraph.getVertexOperatorNames()
                        .get(jobVertex.getID());
                // keep the same order as subJobVertexIDs
                Collections.reverse(subJobVertexNames);

                // 操作符 id 也反转，与上面的名称列表保持一一对应
                List<String> subJobVertexIDs = Lists.reverse(jobVertex.getOperatorIDs()
                        .stream()
                        .map((operatorIDPair) -> operatorIDPair.getGeneratedOperatorID().toString())
                        .collect(Collectors.toList()));

                // 校验解析的id与名称是否在数量上相等，如果不等，则解析失败
                checkSize(subJobVertexIDs, subJobVertexNames);
                List<Tuple2<String, String>> subJobVertices = zipVertexIDAndName(subJobVertexIDs, subJobVertexNames);

                String jobVertexID = jobVertex.getID().toString();
                String jobVertexName = handleName(jobVertex.getName());
                // 入边用上游顶点 id 表示，出边用数据集 id 表示，前端据此把节点连起来
                List<String> inputs = jobVertex.getInputs()
                        .stream().map(edge -> edge.getSourceId().toHexString())
                        .collect(Collectors.toList());
                Map<String, String> inputShipStrategyNames = jobVertex.getInputs()
                        .stream()
                        .collect(Collectors.toMap(jobEdge -> jobEdge.getSourceId().toHexString(), JobEdge::getShipStrategyName));
                List<String> outputs = jobVertex.getProducedDataSets()
                        .stream().map(intermediateDataSet -> intermediateDataSet.getId().toHexString())
                        .collect(Collectors.toList());

                LatencyMarkerInfo latencyMarkerInfo = LatencyMarkerInfo.builder()
                        .setJobVertexName(jobVertexName)
                        .setJobVertexId(jobVertexID)
                        .setInputs(inputs)
                        .setOutput(outputs)
                        .setParallelism(jobVertex.getParallelism())
                        .setMaxParallelism(jobVertex.getMaxParallelism())
                        .setSubJobVertex(subJobVertices)
                        .setInputShipStrategyName(inputShipStrategyNames)
                        .build();

                latencyMarker.put(jobVertexID, latencyMarkerInfo);
            });
            return JSON.toJSONString(latencyMarker);
        } catch (Exception e) {
            logger.info("build LatencyMarker failed.", e);
            return null;
        }
    }

    /** 把 id 与名称按序配对，调用前已通过 checkSize 保证长度一致 */
    private static List<Tuple2<String, String>> zipVertexIDAndName(List<String> subJobVertexIDs, List<String> subJobVertexNames) {
        List<Tuple2<String, String>> subJobVertices = Lists.newArrayList();
        for (int i = 0; i < subJobVertexIDs.size(); i++) {
            subJobVertices.add(new Tuple2<>(subJobVertexIDs.get(i), subJobVertexNames.get(i)));
        }
        return subJobVertices;
    }

    /**
     * todo: remove magic number
     * substring if jobVertexName's length exceeded 203
     */
    private static String handleName(String jobVertexName) {
        if (jobVertexName.length() >= 203) {
            return String.format("%s...%s",jobVertexName.substring(0, 100), jobVertexName.substring(jobVertexName.length()-100));
        } else {
            return jobVertexName;
        }
    }

    /** 数量不一致说明解析结果不可信，直接抛出由上层降级为不展示 DAG */
    private static void checkSize(List<String> ids, List<String> names) {
        if (names == null) {
            throw new PluginDefineException("Error! This jobVertex doesn't have operators.");
        }

        if (ids.size() != names.size()) {
            throw new PluginDefineException("id's size : [" + ids.size() + "] is not equal names's size : [" + names.size() + "]");
        }
    }

}
