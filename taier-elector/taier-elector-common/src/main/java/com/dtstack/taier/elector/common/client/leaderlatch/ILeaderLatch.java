package com.dtstack.taier.elector.common.client.leaderlatch;

import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;

import java.util.Properties;

/**
 * @description  主从选举接口
 * @author changlu
 * @date 2026/1/3 09:13
 */
public interface ILeaderLatch {

    /**
     * 配置参数初始化
     */
    public void init(Properties properties) throws Exception;
    /**
     * 启动主从选举
     */
    public abstract void start(LeaderLatchConfig leaderLatchConfig);

    /**
     * 关闭主从选举
     */
    public abstract void close();

    /**
     * 检查当前节点是否是主节点
     */
    public abstract boolean isLeader();

    /**
     * 添加监听器
     */
    public void addListener(ILeaderLatchListener listener);

}
