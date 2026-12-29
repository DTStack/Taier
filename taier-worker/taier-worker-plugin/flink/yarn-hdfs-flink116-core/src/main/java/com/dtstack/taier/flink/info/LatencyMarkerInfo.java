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

package com.dtstack.taier.flink.info;

import org.apache.flink.api.java.tuple.Tuple2;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 把 JobGraph 的顶点信息转换成前端可渲染的拓扑节点，供 DAG 图展示
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class LatencyMarkerInfo {
    /** 顶点（算子链）名称，过长时会截断以免前端展示溢出 */
    private String jobVertexName;
    /** 顶点 id，既是拓扑节点 key 也是前后端连线依据 */
    private String jobVertexId;
    /** 上游数据集 id，前端据此绘制入边 */
    private List<String> inputs;
    /** 下游数据集 id，前端据此绘制出边 */
    private List<String> output;
    /** 顶点内部的操作符明细，便于下钻查看 */
    private List<SubJobVertices> subJobVertices;

    /** 最大并行度上限 */
    private int maxParallelism;
    /** 实际并行度 */
    private int parallelism;

    /** 私有化，统一通过 Builder 构建以保证字段完整 */
    private LatencyMarkerInfo(String jobVertexName, String jobVertexId, List<String> inputs, List<String> output, int parallelism, int maxParallelism) {
        this.jobVertexName = jobVertexName;
        this.jobVertexId = jobVertexId;
        this.inputs = inputs;
        this.output = output;
        this.parallelism = parallelism;
        this.maxParallelism = maxParallelism;
    }

    /** 顶点内部单个操作符的描述，前端用于展示节点明细 */
    class SubJobVertices {
        /** 操作符 id */
        private String id;
        /** 操作符名称 */
        private String name;

        public SubJobVertices(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return "SubJobVertices{" +
                    "id='" + id + '\'' +
                    ", name='" + name + '\'' +
                    '}';
        }
    }

    public String getJobVertexName() {
        return jobVertexName;
    }

    public void setJobVertexName(String jobVertexName) {
        this.jobVertexName = jobVertexName;
    }

    public String getJobVertexId() {
        return jobVertexId;
    }

    public void setJobVertexId(String jobVertexId) {
        this.jobVertexId = jobVertexId;
    }

    public List<String> getInputs() {
        return inputs;
    }

    public void setInputs(List<String> inputs) {
        this.inputs = inputs;
    }

    public List<SubJobVertices> getSubJobVertices() {
        return subJobVertices;
    }

    public void setSubJobVertices(List<SubJobVertices> subJobVertices) {
        this.subJobVertices = subJobVertices;
    }

    public List<String> getOutput() {
        return output;
    }

    public void setOutput(List<String> output) {
        this.output = output;
    }

    public int getMaxParallelism() {
        return maxParallelism;
    }

    public void setMaxParallelism(int maxParallelism) {
        this.maxParallelism = maxParallelism;
    }

    public int getParallelism() {
        return parallelism;
    }

    public void setParallelism(int parallelism) {
        this.parallelism = parallelism;
    }

    /** 对外暴露构建入口 */
    public static Builder builder() {
        return new Builder();
    }

    /** 构造器，参数较多且需按 JobVertex 逐个组装，避免长参数列表 */
    public static class Builder {
        private String jobVertexName;
        private String jobVertexId;
        private List<String> inputs;
        private List<String> output;
        /** 操作符 id 与名称的二元组，build 时再转成 SubJobVertices */
        private List<Tuple2<String, String>> subJobVertices;
        private int maxParallelism;
        private int parallelism;
        /** 入边的数据分发策略，前端用于标注连线上是 forward/hash 等 */
        private Map<String,String> inputShipStrategyName;

        public Builder setParallelism(int parallelism) {
            this.parallelism = parallelism;
            return this;
        }

        public Builder setMaxParallelism(int maxParallelism) {
            this.maxParallelism = maxParallelism;
            return this;
        }

        public Builder setJobVertexName(String jobVertexName) {
            this.jobVertexName = jobVertexName;
            return this;
        }

        public Builder setJobVertexId(String jobVertexId) {
            this.jobVertexId = jobVertexId;
            return this;
        }

        public Builder setInputs(List<String> inputs) {
            this.inputs = inputs;
            return this;
        }

        public Builder setOutput(List<String> output) {
            this.output = output;
            return this;
        }

        public Builder setSubJobVertex(List<Tuple2<String, String>> subJobVertices) {
            this.subJobVertices = subJobVertices;
            return this;
        }

        public Builder setInputShipStrategyName(Map<String,String> inputShipStrategyName) {
            this.inputShipStrategyName = inputShipStrategyName;
            return this;
        }

        /** 组装最终对象，同时把操作符二元组展开成内部视图 */
        public LatencyMarkerInfo build() {
            LatencyMarkerInfo latencyMarkerInfo = new LatencyMarkerInfo(jobVertexName, jobVertexId, inputs, output,parallelism,maxParallelism);
            List<SubJobVertices> subJobVerticesList = this.subJobVertices.stream()
                    .map(tuple2 -> latencyMarkerInfo.new SubJobVertices(tuple2.f0, tuple2.f1))
                    .collect(Collectors.toList());
            latencyMarkerInfo.setSubJobVertices(subJobVerticesList);
            return latencyMarkerInfo;
        }
    }

    @Override
    public String toString() {
        return "LatencyMarkerInfo{" +
                "jobVertexName='" + jobVertexName + '\'' +
                ", jobVertexId='" + jobVertexId + '\'' +
                ", inputs=" + inputs +
                ", output=" + output +
                ", subJobVertices=" + subJobVertices +
                ", maxParallelism=" + maxParallelism +
                ", parallelism=" + parallelism +
                '}';
    }
}
