package com.dtstack.taier.elector.zookeeper;

import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatCheckService;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.zookeeper.util.ZkUtil;
import org.apache.curator.framework.CuratorFramework;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * @description  基于zk的心跳检测业务实现类
 * @author changlu
 * @date 2026/1/2 11:47
 */
public class ZookeeperHeartBeatCheckService extends BaseHeartBeatCheckService {

    private ZookeeperELectorDTO zookeeperELectorDTO;
    // zk客户端
    private CuratorFramework zkClient;

    @Override
    public void init(Properties properties) throws Exception {
        this.zookeeperELectorDTO = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(properties), ZookeeperELectorDTO.class);

        String zkNodeAddress = zookeeperELectorDTO.getZkNodeAddress();
        // 初始化
        this.zkClient = ZkUtil.createZkClient(zkNodeAddress);
        this.zkClient.start();
    }

    @Override
    protected List<String> queryAllBrokers(String heartbeatPrefix) {
        try {
            if (null != zkClient) {
                // 若是原始路径为/dagschedulex/brokers/127.0.0.1:8080/heart、/dagschedulex/brokers/127.0.0.1:8081/heart
                // 示范：这里heartbeatPrefix为/dagschedulex/brokers，那么brokers就是127.0.0.1:8080、127.0.0.1:8081，只会获取到下一级的一组列表
                List<String> brokers = zkClient.getChildren().forPath(heartbeatPrefix);
                return brokers;
            }
        } catch (Exception e) {
            LOGGER.error("queryAllBrokers error:", e);
        }
        return new ArrayList<>();
    }

    @Override
    protected HeartBeatNode getHeartBeatNode(String nodePath) {
        return ZkUtil.getBrokerHeartNode(zkClient, nodePath);
    }

    @Override
    protected void updateDisableHeartBeat(String nodePath, HeartBeatNode currentNode, HeartBeatNode needSetDisableNode) {
        ZkUtil.updateHeartBeat(zkClient, nodePath, needSetDisableNode);
    }
}
