package com.dtstack.taier.elector.zookeeper.util;

import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.exception.HeartBeatException;
import com.dtstack.taier.elector.core.exception.LeaderElectorException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @description zk的业务封装类
 * @author changlu
 * @date 2026/1/1 11:19
 */
public class ZkUtil {

    private static final Logger log = LoggerFactory.getLogger(ZkUtil.class);

    /**
     * 创建zk节点
     */
    public static void createNodeIfNotExists(CuratorFramework zkClient, String node, Object obj){
        ObjectMapper objectMapper = new ObjectMapper();
        try {
            if (zkClient.checkExists().forPath(node) == null) {
                if (obj != null) {
                    zkClient.create()
                            // zk中的机制是如：/dagschedulex/brokers/127.0.0.1:8080/heart，需要一个路径一个路径去创建，无法直接创建完整路径
                            // 该方法为：即使父节点不存在也能自动创建。
                            .creatingParentsIfNeeded()
                            .forPath(node, objectMapper.writeValueAsBytes(obj));
                } else {
                    zkClient.create().forPath(node);
                }
            }
        }catch (Exception e){
            throw new LeaderElectorException(String.format("ZkService createNodeIfNotExists error! node: %s", node), e);
        }
    }

    /**
     * 更新路径节点
     * @param heartbeatPath String
     * @param newNode HeartBeatNode
     * @return void
     */
    public static void updateHeartBeat(CuratorFramework zkClient, String heartbeatPath, HeartBeatNode newNode) {
        ObjectMapper objectMapper = new ObjectMapper();
        try {
            zkClient.setData().forPath(heartbeatPath,
                    objectMapper.writeValueAsBytes(newNode));
        } catch (Exception e) {
            throw new HeartBeatException(String.format("updateHeartBeat error! heartbeatPath: %s", heartbeatPath), e);
        }
    }

    /**
     * 获取到心跳对象
     * @param zkClient CuratorFramework
     * @param nodePath String
     * @return HeartBeatNode
     */
    public static HeartBeatNode getBrokerHeartNode(CuratorFramework zkClient, String nodePath) {
        ObjectMapper objectMapper = new ObjectMapper();
        try {
            return objectMapper.readValue(zkClient.getData()
                    .forPath(nodePath), HeartBeatNode.class);
        } catch (Exception e) {
            log.error("{}:getBrokerHeartNode error:", nodePath, e);
        }
        return HeartBeatNode.initNullHeartBeatNode();
    }

    public static CuratorFramework createZkClient(String zkNodeAddress) {
        return CuratorFrameworkFactory.newClient(
                zkNodeAddress, new ExponentialBackoffRetry(1000, 3));
    }
}
