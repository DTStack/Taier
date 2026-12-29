package com.dtstack.taier.elector.common.component;


import com.dtstack.taier.elector.common.util.CommonUtil;

/**
 * 心跳检测配置类
 * 使用Builder模式构建，所有参数如果没有设置则使用最大值作为默认值
 */
public class HeartBeatCheckSetting {

    // 默认值常量（最大值）
    public static final int DEFAULT_CHECK_INTERVAL = 2000;
    public static final int DEFAULT_OUTAGE_THRESHOLD = 10;
    public static final int DEFAULT_RESTART_THRESHOLD = 30;
    public static final long DEFAULT_STOP_HEALTH_CHECK_SEQ = -1L;

    // 心跳检测的核心配置项
    // 心跳检测的间隔时间
    private final int checkInterval;
    // 检测心跳停止的
    private final int outageThreshold;
    private final int restartThreshold;
    private final long stopHealthCheckSeq;

    // 心跳路径
    private DefaultHeartBeatPath defaultHeartBeatPath;

    private HeartBeatCheckSetting(Builder builder) {
        this.checkInterval = CommonUtil.getOrDefault(builder.checkInterval, DEFAULT_CHECK_INTERVAL);
        this.outageThreshold = CommonUtil.getOrDefault(builder.outageThreshold, DEFAULT_OUTAGE_THRESHOLD);
        this.restartThreshold = CommonUtil.getOrDefault(builder.restartThreshold, DEFAULT_RESTART_THRESHOLD);
        this.stopHealthCheckSeq = CommonUtil.getOrDefault(builder.stopHealthCheckSeq, DEFAULT_STOP_HEALTH_CHECK_SEQ);

        this.defaultHeartBeatPath =  CommonUtil.getOrDefault(builder.defaultHeartBeatPath, new DefaultHeartBeatPath());
    }

    public static Builder builder() {
        return new Builder();
    }

    // Getters
    public int getCheckInterval() {
        return checkInterval;
    }

    public int getOutageThreshold() {
        return outageThreshold;
    }

    public int getRestartThreshold() {
        return restartThreshold;
    }

    public long getStopHealthCheckSeq() {
        return stopHealthCheckSeq;
    }

    public DefaultHeartBeatPath getDefaultHeartBeatPath() {
        return defaultHeartBeatPath;
    }

    /**
     * Builder内部类
     * 注意：Builder中不设置默认值，所有字段初始为null
     */
    public static class Builder {
        private Integer checkInterval;
        private Integer outageThreshold;
        private Integer restartThreshold;
        private Long stopHealthCheckSeq;
        private DefaultHeartBeatPath defaultHeartBeatPath;

        public Builder checkInterval(int checkInterval) {
            if (checkInterval <= 0) {
                throw new IllegalArgumentException("checkInterval must be positive");
            }
            this.checkInterval = checkInterval;
            return this;
        }

        public Builder outageThreshold(int outageThreshold) {
            if (outageThreshold <= 0) {
                throw new IllegalArgumentException("outageThreshold must be positive");
            }
            this.outageThreshold = outageThreshold;
            return this;
        }

        public Builder restartThreshold(int restartThreshold) {
            if (restartThreshold <= 0) {
                throw new IllegalArgumentException("restartThreshold must be positive");
            }
            this.restartThreshold = restartThreshold;
            return this;
        }

        public Builder stopHealthCheckSeq(long stopHealthCheckSeq) {
            this.stopHealthCheckSeq = stopHealthCheckSeq;
            return this;
        }

        public Builder defaultHeartBeatPath(DefaultHeartBeatPath defaultHeartBeatPath) {
            this.defaultHeartBeatPath = defaultHeartBeatPath;
            return this;
        }

        public HeartBeatCheckSetting build() {
            // 参数校验（只校验已设置的值）
            if (restartThreshold != null && outageThreshold != null && restartThreshold < outageThreshold) {
                throw new IllegalArgumentException("restartThreshold must be >= outageThreshold");
            }
            return new HeartBeatCheckSetting(this);
        }
    }

    @Override
    public String toString() {
        return "HeartBeatCheckSetting{" +
                "checkInterval=" + (checkInterval == DEFAULT_CHECK_INTERVAL ? "MAX_VALUE" : checkInterval) +
                ", outageThreshold=" + (outageThreshold == DEFAULT_OUTAGE_THRESHOLD ? "MAX_VALUE" : outageThreshold) +
                ", restartThreshold=" + (restartThreshold == DEFAULT_RESTART_THRESHOLD ? "MAX_VALUE" : restartThreshold) +
                ", stopHealthCheckSeq=" + (stopHealthCheckSeq == DEFAULT_STOP_HEALTH_CHECK_SEQ ? "MAX_VALUE" : stopHealthCheckSeq) +
                '}';
    }
}
