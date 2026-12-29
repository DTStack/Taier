package com.dtstack.taier.elector.zookeeper;

import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatService;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.exception.HeartBeatException;
import com.dtstack.taier.elector.zookeeper.util.ZkUtil;
import com.google.common.collect.Lists;
import org.apache.curator.framework.CuratorFramework;

import java.util.List;
import java.util.Properties;

/**
 * @description  zk的心跳服务类
 * @author changlu
 * @date 2025/12/31 21:37
 */
public class ZookeeperHeartBeatService extends BaseHeartBeatService {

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
    protected HeartBeatNode readCurHeartBeat(String heartbeatPath) {
        HeartBeatNode target = null;
        try {
            target = ZkUtil.getBrokerHeartNode(zkClient, heartbeatPath);
        } catch (Exception e) {
            throw new HeartBeatException(String.format("ZookeeperHeartBeatService readCurHeartBeat error!, heartbeatPath: %s", heartbeatPath), e);
        }
        return target;
    }

    @Override
    protected void updateLatestHeartBeat(String heartbeatPath, HeartBeatNode newNode) {
        ZkUtil.updateHeartBeat(zkClient, heartbeatPath, newNode);

        LOGGER.info("心跳发送成功 - 节点: {}, seq: {}", localAddress, newNode.getSeq());
    }

    @Override
    protected void initHeartBeat() {
        ZkUtil.createNodeIfNotExists(zkClient, heartbeatPath, HeartBeatNode.initHeartBeatNode());
    }

    @Override
    public List<String> queryAllAliveBrokers(String heartbeatPrefix) {
        List<String> alives = Lists.newArrayList();
        try {
            if (null != zkClient) {
                // 若是原始路径为/dagschedulex/brokers/127.0.0.1:8080/heart、/dagschedulex/brokers/127.0.0.1:8081/heart
                // 示范：这里heartbeatPrefix为/dagschedulex/brokers，那么brokers就是127.0.0.1:8080、127.0.0.1:8081，只会获取到下一级的一组列表
                List<String> brokers = zkClient.getChildren().forPath(heartbeatPrefix);
                for (String broker : brokers) {
                    HeartBeatNode brokerHeartNode = getBrokerHeartNode(broker);
                    if (brokerHeartNode.getAlive()) {
                        alives.add(broker);
                    }
                }
            }

        } catch (Exception e) {
            LOGGER.error("getBrokersChildren error:", e);
        }
        return alives;
    }

    public HeartBeatNode getBrokerHeartNode(String nodeIp) {
        String nodePath = generateHeartbeatPath(nodeIp);
        return ZkUtil.getBrokerHeartNode(zkClient, nodePath);
    }
}
