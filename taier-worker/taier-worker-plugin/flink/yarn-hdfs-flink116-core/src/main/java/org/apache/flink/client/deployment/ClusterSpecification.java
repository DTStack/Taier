/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.flink.client.deployment;

import org.apache.flink.client.program.PackagedProgram;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.jobgraph.SavepointRestoreSettings;

import java.io.File;
import java.net.URL;
import java.util.List;

/**
 * Description of the cluster to start by the {@link ClusterDescriptor}.
 *
 * <p>基线：Flink 1.16.2 官方实现（不可变，只有 3 个 getter + 内部 Builder）。
 *
 * <p>Taier 扩展点：
 *
 * <ul>
 *   <li>{@code priority} / {@code parallelism}：YARN 队列优先级与作业并行度
 *   <li>{@code classPaths} / {@code entryPointClass} / {@code programArgs} / {@code jarFile} /
 *       {@code spSetting}：延迟创建 PackagedProgram 所需的全部原料
 *   <li>{@code createProgramDelay}：开启后由 {@code YarnClusterDescriptor} 在集群启动后
 *       才用上述原料现场构建 JobGraph，对应「先起集群，再决定跑什么」的提交策略
 *   <li>{@code jobGraph} / {@code program}：延迟创建完成后回填，供调用方取用
 * </ul>
 *
 * <p>注意：官方 1.16.2 的 {@code ClusterSpecificationBuilder} 依赖本类的私有构造器，
 * 因此必须与 Builder 一起整体替换，不能只替换外层类。
 */
public final class ClusterSpecification {

    /**
     * 默认值严格对齐官方 1.16.2（见 ClusterSpecificationBuilder 构造器字节码：
     * masterMemoryMB=768、taskManagerMemoryMB=1024、slotsPerTaskManager=1）。
     * 注意 taskManagerMemoryMB 官方是 1024，不是 1.12 dt fork 里的 768。
     */
    private static final int DEFAULT_MASTER_MEMORY_MB = 768;
    private static final int DEFAULT_TASK_MANAGER_MEMORY_MB = 1024;

    private int masterMemoryMB = DEFAULT_MASTER_MEMORY_MB;
    private int taskManagerMemoryMB = DEFAULT_TASK_MANAGER_MEMORY_MB;
    private int slotsPerTaskManager = 1;

    private int priority = 0;
    private int parallelism = 1;

    /** 延迟创建完成后回填的 JobGraph */
    private JobGraph jobGraph;

    /** Savepoint 恢复设置 */
    private SavepointRestoreSettings spSetting;

    /** 用户 jar 依赖 */
    private List<URL> classPaths;

    /** 用户作业主类 */
    private String entryPointClass;

    /** 用户作业参数 */
    private String[] programArgs;

    /** 用户作业 jar */
    private File jarFile;

    /** 延迟到 YarnClusterDescriptor 中再构建 PackagedProgram */
    private boolean createProgramDelay = false;

    /** 包含任务的执行信息，能够构建 jobGraph */
    private PackagedProgram program;

    private ClusterSpecification() {}

    private ClusterSpecification(int masterMemoryMB, int taskManagerMemoryMB, int slotsPerTaskManager) {
        this.masterMemoryMB = masterMemoryMB;
        this.taskManagerMemoryMB = taskManagerMemoryMB;
        this.slotsPerTaskManager = slotsPerTaskManager;
    }

    public static ClusterSpecification newInstance(
            int masterMemoryMB, int taskManagerMemoryMB, int slotsPerTaskManager) {
        ClusterSpecification clusterSpecification = new ClusterSpecification();
        clusterSpecification.setMasterMemoryMB(masterMemoryMB);
        clusterSpecification.setTaskManagerMemoryMB(taskManagerMemoryMB);
        clusterSpecification.setSlotsPerTaskManager(slotsPerTaskManager);
        return clusterSpecification;
    }

    public static ClusterSpecification newInstance(
            int masterMemoryMB,
            int taskManagerMemoryMB,
            int slotsPerTaskManager,
            int parallelism,
            int priority) {
        ClusterSpecification clusterSpecification =
                newInstance(masterMemoryMB, taskManagerMemoryMB, slotsPerTaskManager);
        clusterSpecification.setParallelism(parallelism);
        clusterSpecification.setPriority(priority);
        return clusterSpecification;
    }

    // ---------------------------------------------------------------------
    // 官方 1.16.2 基线方法（Flink 内部依赖，签名不可变）
    // ---------------------------------------------------------------------

    public int getMasterMemoryMB() {
        return masterMemoryMB;
    }

    public int getTaskManagerMemoryMB() {
        return taskManagerMemoryMB;
    }

    public int getSlotsPerTaskManager() {
        return slotsPerTaskManager;
    }

    // ---------------------------------------------------------------------
    // Taier 扩展
    // ---------------------------------------------------------------------

    /** 兼容原有命名（1.12 时期的 getJobMasterMemoryMB） */
    public int getJobMasterMemoryMB() {
        return masterMemoryMB;
    }

    public void setJobMasterMemoryMB(int jobMasterMemoryMB) {
        this.masterMemoryMB = jobMasterMemoryMB;
    }

    public void setMasterMemoryMB(int masterMemoryMB) {
        this.masterMemoryMB = masterMemoryMB;
    }

    public void setTaskManagerMemoryMB(int taskManagerMemoryMB) {
        this.taskManagerMemoryMB = taskManagerMemoryMB;
    }

    public void setSlotsPerTaskManager(int slotsPerTaskManager) {
        this.slotsPerTaskManager = slotsPerTaskManager;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public int getParallelism() {
        return parallelism;
    }

    public void setParallelism(int parallelism) {
        this.parallelism = parallelism;
    }

    public JobGraph getJobGraph() {
        return jobGraph;
    }

    public void setJobGraph(JobGraph jobGraph) {
        this.jobGraph = jobGraph;
    }

    public SavepointRestoreSettings getSpSetting() {
        return spSetting;
    }

    public void setSpSetting(SavepointRestoreSettings spSetting) {
        this.spSetting = spSetting;
    }

    public List<URL> getClassPaths() {
        return classPaths;
    }

    public void setClassPaths(List<URL> classPaths) {
        this.classPaths = classPaths;
    }

    public String getEntryPointClass() {
        return entryPointClass;
    }

    public void setEntryPointClass(String entryPointClass) {
        this.entryPointClass = entryPointClass;
    }

    public String[] getProgramArgs() {
        return programArgs;
    }

    public void setProgramArgs(String[] programArgs) {
        this.programArgs = programArgs;
    }

    public File getJarFile() {
        return jarFile;
    }

    public void setJarFile(File jarFile) {
        this.jarFile = jarFile;
    }

    public boolean isCreateProgramDelay() {
        return createProgramDelay;
    }

    public void setCreateProgramDelay(boolean createProgramDelay) {
        this.createProgramDelay = createProgramDelay;
    }

    public PackagedProgram getProgram() {
        return program;
    }

    public void setProgram(PackagedProgram program) {
        this.program = program;
    }

    @Override
    public String toString() {
        return "ClusterSpecification{"
                + "masterMemoryMB="
                + masterMemoryMB
                + ", taskManagerMemoryMB="
                + taskManagerMemoryMB
                + ", slotsPerTaskManager="
                + slotsPerTaskManager
                + ", parallelism="
                + parallelism
                + ", priority="
                + priority
                + '}';
    }

    /**
     * 官方 1.16.2 的 Builder，必须随外层类一起保留：
     * Flink 内部（AbstractContainerizedClusterClientFactory 等）通过它创建 ClusterSpecification。
     */
    public static class ClusterSpecificationBuilder {

        private int masterMemoryMB = DEFAULT_MASTER_MEMORY_MB;
        private int taskManagerMemoryMB = DEFAULT_TASK_MANAGER_MEMORY_MB;
        private int slotsPerTaskManager = 1;

        public ClusterSpecificationBuilder() {}

        public ClusterSpecificationBuilder setMasterMemoryMB(int masterMemoryMB) {
            this.masterMemoryMB = masterMemoryMB;
            return this;
        }

        public ClusterSpecificationBuilder setTaskManagerMemoryMB(int taskManagerMemoryMB) {
            this.taskManagerMemoryMB = taskManagerMemoryMB;
            return this;
        }

        public ClusterSpecificationBuilder setSlotsPerTaskManager(int slotsPerTaskManager) {
            this.slotsPerTaskManager = slotsPerTaskManager;
            return this;
        }

        public ClusterSpecification createClusterSpecification() {
            return new ClusterSpecification(
                    masterMemoryMB, taskManagerMemoryMB, slotsPerTaskManager);
        }
    }
}
