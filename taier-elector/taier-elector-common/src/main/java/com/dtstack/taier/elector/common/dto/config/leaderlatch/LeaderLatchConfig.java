package com.dtstack.taier.elector.common.dto.config.leaderlatch;

import com.dtstack.taier.elector.common.util.CommonUtil;

import java.util.Properties;

/**
 * @description  基础leaderlatch的配置类
 * @author changlu
 * @date 2026/2/20 14:30
 */
public class LeaderLatchConfig {

    // 默认值常量
    public static final String DEFAULT_LATCH_PATH = "/elector/leader";

    // 必填参数
    protected String latchPath;
    protected String localAddress;

    // 额外参数调整
    protected Properties settings;

    protected LeaderLatchConfig() {}

    private LeaderLatchConfig(Builder builder) {
        this.latchPath = CommonUtil.getOrDefault(builder.latchPath, DEFAULT_LATCH_PATH);
        this.localAddress = builder.localAddress;
        this.settings = CommonUtil.getOrDefault(builder.settings, new Properties());
    }

    public static Builder builder() {
        return new Builder();
    }

    // Getters
    public String getLatchPath() {
        return latchPath;
    }

    public String getLocalAddress() {
        return localAddress;
    }

    public Properties getProperties() {
        return settings;
    }

    @Override
    public String toString() {
        return "LeaderLatchConfig{" +
                "latchPath='" + latchPath + '\'' +
                ", localAddress='" + localAddress + '\'' +
                ", settings=" + settings +
                '}';
    }

    /**
     * Builder 内部类
     * 注意：Builder中不设置默认值，所有字段初始为null
     */
    public static class Builder {
        private String latchPath;
        private String localAddress;
        private Properties settings;

        public Builder latchPath(String latchPath) {
            if (latchPath == null || latchPath.trim().isEmpty()) {
                throw new IllegalArgumentException("latchPath must not be null or empty");
            }
            this.latchPath = latchPath;
            return this;
        }

        public Builder localAddress(String localAddress) {
            if (localAddress == null || localAddress.trim().isEmpty()) {
                throw new IllegalArgumentException("localAddress must not be null or empty");
            }
            this.localAddress = localAddress;
            return this;
        }

        public Builder settings(Properties settings) {
            this.settings = settings;
            return this;
        }

        public LeaderLatchConfig build() {
            // 必填参数校验
            if (localAddress == null || localAddress.trim().isEmpty()) {
                throw new IllegalArgumentException("localAddress is required");
            }

            // latchPath如果没有设置，会使用默认值
            return new LeaderLatchConfig(this);
        }
    }
}
