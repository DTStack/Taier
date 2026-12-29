package com.dtstack.taier.elector.common.component;


import com.dtstack.taier.elector.common.constant.ElectorConstant;

/**
 * @description  心跳路径实体类
 * @author changlu
 * @date 2026/1/2 21:50
 */
public class DefaultHeartBeatPath {

    // 心跳默认前缀地址
    private final String heartBeatPrefixPath;
    // 心跳模板路径
    private final String heartBeatPathTemplate;

    public DefaultHeartBeatPath() {
        this(ElectorConstant.HEARTBEAT_PATH_PREFIX);
    }

    public DefaultHeartBeatPath(String heartBeatPrefixPath) {
        this.heartBeatPrefixPath = heartBeatPrefixPath;
        this.heartBeatPathTemplate = this.heartBeatPrefixPath + "/%s" + "/heart";
    }

    /**
     * 生成心跳节点路径
     */
    public String generateHeartbeatPath(String nodeIp) {
        return String.format(heartBeatPathTemplate, nodeIp);
    }

    /**
     * 获取心跳路径前缀
     */
    public String getHeartbeatPathPrefix() {
        return heartBeatPrefixPath;
    }

}
