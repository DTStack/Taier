package com.dtstack.taier.elector.common.client.heartbeat;

import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;

import java.util.List;
import java.util.Properties;

/**
 * 心跳服务接口
 */
public interface IHeartBeatService {

    /**
     * 配置参数初始化
     */
    void init(Properties properties) throws Exception;

    /**
     * 启动心跳发送
     */
    void startSendHeartBeat(String nodeIp, DefaultHeartBeatPath defaultHeartBeatPath);

    /**
     * 停止心跳发送
     */
    void stop();

    /**
     * 检查心跳是否在运行
     */
    boolean isRunning();

    /**
     * 获取节点IP
     */
    String getLocalAddress();

    /**
     * 获取所有存活节点
     * @param
     * @return List<String>
     */
    List<String> getAllAliveBrokers();
}
