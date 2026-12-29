package com.dtstack.taier.elector.common.client.heartbeat;

/**
 * 故障转移监听器接口
 */
public interface IFailoverListener {

    /**
     * 执行故障转移逻辑
     * @param nodeIp 故障节点的IP地址
     */
    void executeFailover(String nodeIp);

    /**
     * 获取监听器名称（用于日志和调试）
     */
    default String getName() {
        return this.getClass().getSimpleName();
    }
}
