package com.dtstack.taier.elector.common.config.leaderelector;

import com.alibaba.fastjson.JSON;
import com.dtstack.taier.elector.common.exception.ElectorClientException;
import com.dtstack.taier.elector.common.util.CommonUtil;
import com.dtstack.taier.elector.common.util.PublicUtil;

import java.io.IOException;
import java.util.Properties;

/**
 * @description  rdbmsLeaderLatchSetting
 * @author changlu
 * @date 2026/2/20 23:14
 */
public class RdbmsLeaderLatchSetting{

    // 默认值常量
    public static final long DEFAULT_INIT_EXPIRE_TIME_MS = 60 * 1000;          // 初始过期时间 1分钟
    public static final long DEFAULT_REFRESH_INTERVAL_MS = 10 * 1000;         // 主节点刷新间隔 10秒
    public static final long DEFAULT_CHECK_INTERVAL_MS = 10 * 1000;           // 从节点检查间隔 10秒
    public static final long DEFAULT_REMAIN_EXPIRE_TIME_MS = 30 * 1000;       // 剩余时间阈值 30秒
    public static final long DEFAULT_REFRESH_EXTENSION_TIME_MS = 60 * 1000;   // 续期延长时间 60秒

    // 配置参数（可调整）
    private Long initExpireTimeMs;          // 初始过期时间
    private Long refreshIntervalMs;         // 主节点刷新间隔
    private Long checkIntervalMs;           // 从节点检查间隔
    private Long remainExpireTimeMs;        // 剩余时间阈值
    private Long refreshExtensionTimeMs;    // 续期延长时间

    protected RdbmsLeaderLatchSetting(){}

    private RdbmsLeaderLatchSetting(Builder builder) {
        this.initExpireTimeMs = CommonUtil.getOrDefault(builder.initExpireTimeMs, DEFAULT_INIT_EXPIRE_TIME_MS);
        this.refreshIntervalMs = CommonUtil.getOrDefault(builder.refreshIntervalMs, DEFAULT_REFRESH_INTERVAL_MS);
        this.checkIntervalMs = CommonUtil.getOrDefault(builder.checkIntervalMs, DEFAULT_CHECK_INTERVAL_MS);
        this.remainExpireTimeMs = CommonUtil.getOrDefault(builder.remainExpireTimeMs, DEFAULT_REMAIN_EXPIRE_TIME_MS);
        this.refreshExtensionTimeMs = CommonUtil.getOrDefault(builder.refreshExtensionTimeMs, DEFAULT_REFRESH_EXTENSION_TIME_MS);
    }

    public static Builder builder() {
        return new Builder();
    }

    // Getters
    public long getInitExpireTimeMs() {
        return initExpireTimeMs;
    }

    public long getRefreshIntervalMs() {
        return refreshIntervalMs;
    }

    public long getCheckIntervalMs() {
        return checkIntervalMs;
    }

    public long getRemainExpireTimeMs() {
        return remainExpireTimeMs;
    }

    public long getRefreshExtensionTimeMs() {
        return refreshExtensionTimeMs;
    }

    @Override
    public String toString() {
        return "LeaderLatchSetting{" +
                "initExpireTimeMs=" + (initExpireTimeMs == DEFAULT_INIT_EXPIRE_TIME_MS ? "DEFAULT" : initExpireTimeMs) +
                ", refreshIntervalMs=" + (refreshIntervalMs == DEFAULT_REFRESH_INTERVAL_MS ? "DEFAULT" : refreshIntervalMs) +
                ", checkIntervalMs=" + (checkIntervalMs == DEFAULT_CHECK_INTERVAL_MS ? "DEFAULT" : checkIntervalMs) +
                ", remainExpireTimeMs=" + (remainExpireTimeMs == DEFAULT_REMAIN_EXPIRE_TIME_MS ? "DEFAULT" : remainExpireTimeMs) +
                ", refreshExtensionTimeMs=" + (refreshExtensionTimeMs == DEFAULT_REFRESH_EXTENSION_TIME_MS ? "DEFAULT" : refreshExtensionTimeMs) +
                '}';
    }

    /**
     * Builder 内部类
     * 注意：Builder中不设置默认值，所有字段初始为null
     */
    public static class Builder {
        private Long initExpireTimeMs;
        private Long refreshIntervalMs;
        private Long checkIntervalMs;
        private Long remainExpireTimeMs;
        private Long refreshExtensionTimeMs;

        public Builder initExpireTimeMs(long initExpireTimeMs) {
            if (initExpireTimeMs <= 0) {
                throw new IllegalArgumentException("initExpireTimeMs must be positive");
            }
            this.initExpireTimeMs = initExpireTimeMs;
            return this;
        }

        public Builder refreshIntervalMs(long refreshIntervalMs) {
            if (refreshIntervalMs <= 0) {
                throw new IllegalArgumentException("refreshIntervalMs must be positive");
            }
            this.refreshIntervalMs = refreshIntervalMs;
            return this;
        }

        public Builder checkIntervalMs(long checkIntervalMs) {
            if (checkIntervalMs <= 0) {
                throw new IllegalArgumentException("checkIntervalMs must be positive");
            }
            this.checkIntervalMs = checkIntervalMs;
            return this;
        }

        public Builder remainExpireTimeMs(long remainExpireTimeMs) {
            if (remainExpireTimeMs <= 0) {
                throw new IllegalArgumentException("remainExpireTimeMs must be positive");
            }
            this.remainExpireTimeMs = remainExpireTimeMs;
            return this;
        }

        public Builder refreshExtensionTimeMs(long refreshExtensionTimeMs) {
            if (refreshExtensionTimeMs <= 0) {
                throw new IllegalArgumentException("refreshExtensionTimeMs must be positive");
            }
            this.refreshExtensionTimeMs = refreshExtensionTimeMs;
            return this;
        }

        public RdbmsLeaderLatchSetting build() {
            // 可以添加一些参数之间的逻辑校验，例如：
            // if (refreshIntervalMs != null && initExpireTimeMs != null && refreshIntervalMs >= initExpireTimeMs) {
            //     throw new IllegalArgumentException("refreshIntervalMs must be less than initExpireTimeMs");
            // }
            return new RdbmsLeaderLatchSetting(this);
        }
    }

    public Properties toProperties() {
        // 参考：enginePlugin逻辑中会将json字符串转换为Properties传递给插件的init方法
        // PublicUtil.jsonStrToPropertiesWithOutNull(pluginInfo);
        String pluginInfo = JSON.toJSONString(this);
        try {
            return PublicUtil.jsonStrToObjectWithOutNull(pluginInfo, Properties.class);
        } catch (IOException e) {
            throw new ElectorClientException(String.format("class: %s toProperties error, val: %s", this.getClass().getName(), this), e);
        }
    }
}
