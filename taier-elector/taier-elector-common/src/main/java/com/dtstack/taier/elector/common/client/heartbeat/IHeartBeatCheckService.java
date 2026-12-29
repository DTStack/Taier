package com.dtstack.taier.elector.common.client.heartbeat;

import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;

import java.util.Properties;

/**
 * 心跳检测服务接口
 */
public interface IHeartBeatCheckService {

    /**
     * 配置参数初始化
     */
    void init(Properties properties) throws Exception;

    /**
     * 启动心跳检测
     */
    void start(String localAddress, HeartBeatCheckSetting heartBeatCheckSetting);

    /**
     * 停止心跳检测
     */
    void stop();

    /**
     * 检查是否在运行
     */
    boolean isRunning();

    /**
     * 添加故障转移监听器
     * @param listener IFailoverListener
     */
    void addFailoverListener(IFailoverListener listener);
}
