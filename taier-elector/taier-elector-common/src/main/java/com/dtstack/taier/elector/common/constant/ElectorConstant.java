package com.dtstack.taier.elector.common.constant;

/**
 * @description  常量类
 * @author changlu
 * @date 2025/12/21 22:55
 */
public interface ElectorConstant {

    // 心跳默认前缀地址
    String HEARTBEAT_PATH_PREFIX = "/dagschedulex/brokers";

    // 心跳模板路径
    String HEARTBEAT_PATH_TEMPLATE = HEARTBEAT_PATH_PREFIX + "/%s" + "/heart";

    // LeaderLatchConfig 配置参数解析属性
    String LEADER_LATCH_CONFIG_ELECTOR_SOURCE_NAME = "iElectorSource";
    String LEADER_LATCH_CONFIG_SETTING_NAME = "leaderLatchSetting";

    /**
     * 生成心跳节点路径
     */
    public static String generateHeartbeatPath(String nodeIp) {
        return String.format(HEARTBEAT_PATH_TEMPLATE, nodeIp);
    }

    /**
     * 获取心跳路径前缀
     */
    public static String getHeartbeatPathPrefix() {
        return HEARTBEAT_PATH_PREFIX;
    }
}
