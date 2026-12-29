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

package com.dtstack.taier.flink.info.resource;

/**
 * JobManager /taskmanagers 接口返回的单个 TaskManager 信息，用于定位容器日志与统计 slot
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class TaskManagerInfo {
    /** 容器 id，Yarn 容器日志地址中的 containerId */
    String id;
    /** akka 地址，可从中解析出容器所在主机 */
    String path;
    int dataPort;
    /** 距上次心跳的毫秒数，可用于判断实例是否僵死 */
    long timeSinceLastHeartbeat;
    /** slot 总数 */
    int slotsNumber;
    /** 空闲 slot 数 */
    int freeSlots;
    /** 硬件资源信息 */
    Hardware hardware;


    public TaskManagerInfo() {

    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public int getDataPort() {
        return dataPort;
    }

    public void setDataPort(int dataPort) {
        this.dataPort = dataPort;
    }

    public long getTimeSinceLastHeartbeat() {
        return timeSinceLastHeartbeat;
    }

    public void setTimeSinceLastHeartbeat(long timeSinceLastHeartbeat) {
        this.timeSinceLastHeartbeat = timeSinceLastHeartbeat;
    }

    public int getSlotsNumber() {
        return slotsNumber;
    }

    public void setSlotsNumber(int slotsNumber) {
        this.slotsNumber = slotsNumber;
    }

    public int getFreeSlots() {
        return freeSlots;
    }

    public void setFreeSlots(int freeSlots) {
        this.freeSlots = freeSlots;
    }

    public Hardware getHardware() {
        return hardware;
    }

    public void setHardware(Hardware hardware) {
        this.hardware = hardware;
    }

    /** TaskManager 所在机器的硬件资源，前端展示资源占用时使用 */
    static class Hardware {
        int cpuCores;
        long physicalMemory;
        long freeMemory;
        long managedMemory;

        public int getCpuCores() {
            return cpuCores;
        }

        public void setCpuCores(int cpuCores) {
            this.cpuCores = cpuCores;
        }

        public long getPhysicalMemory() {
            return physicalMemory;
        }

        public void setPhysicalMemory(long physicalMemory) {
            this.physicalMemory = physicalMemory;
        }

        public long getFreeMemory() {
            return freeMemory;
        }

        public void setFreeMemory(long freeMemory) {
            this.freeMemory = freeMemory;
        }

        public long getManagedMemory() {
            return managedMemory;
        }

        public void setManagedMemory(long managedMemory) {
            this.managedMemory = managedMemory;
        }
    }

}
