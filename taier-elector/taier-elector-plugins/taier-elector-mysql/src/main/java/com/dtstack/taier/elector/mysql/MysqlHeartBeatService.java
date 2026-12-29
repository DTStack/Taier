package com.dtstack.taier.elector.mysql;

import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatService;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.util.NodeUtil;
import com.dtstack.taier.elector.mysql.dao.MysqlLeaderLatchRepository;
import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;
import com.dtstack.taier.elector.mysql.util.MysqlRepositoryFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * MySQL实现的心跳服务
 */
public class MysqlHeartBeatService extends BaseHeartBeatService {

    private MysqlLeaderLatchRepository repository;

    @Override
    public void init(Properties properties) throws Exception {
        MysqlElectorDTO mysqlElectorDTO = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(properties), MysqlElectorDTO.class);
        this.repository = MysqlRepositoryFactory.buildMysqlRepository(mysqlElectorDTO);
    }

    @Override
    protected void updateLatestHeartBeat(String heartbeatPath, HeartBeatNode newNode) {
        // 查询当前记录
        LeaderLatch record = repository.selectValidLeader(heartbeatPath);
        if (record == null) {
            LOGGER.warn("心跳记录不存在, initHeartBeat失效: {}", heartbeatPath);
            return;
        }
        // 更新记录
        record.setStoreInfo(serializeHeartBeatNode(newNode));
        repository.updateById(record);

        LOGGER.info("心跳发送成功 - 节点: {}, seq: {}", localAddress, newNode.getSeq());
    }

    @Override
    protected HeartBeatNode readCurHeartBeat(String heartbeatPath) {
        // 查询当前记录
        LeaderLatch record = repository.selectValidLeader(heartbeatPath);
        if (record == null) {
            LOGGER.info("心跳记录不存在, initHeartBeat失效: {}", heartbeatPath);
            return null;
        }
        // 获取历史心跳号
        if (record.getStoreInfo() != null) {
            return deserializeHeartBeatNode(record.getStoreInfo());
        }
        return null;
    }

    @Override
    protected void initHeartBeat() {
        try {
            // 删除旧记录
            repository.deleteLeader(heartbeatPath, localAddress);

            // 插入新记录
            HeartBeatNode node = HeartBeatNode.initHeartBeatNode();
            LeaderLatch record = new LeaderLatch();
            record.setLatchPath(heartbeatPath);
            record.setNodeIp(localAddress);
            record.setStoreInfo(serializeHeartBeatNode(node));
            record.setExpireTime(null);

            boolean res = repository.insertLeader(record);
            if (res) {
                LOGGER.info("初始化心跳记录成功: {}", heartbeatPath);
            } else {
                LOGGER.error("初始化心跳记录失败: {}", heartbeatPath);
            }
        } catch (Exception e) {
            LOGGER.error("初始化心跳记录异常", e);
            throw new RuntimeException("初始化心跳记录失败", e);
        }
    }

    @Override
    public List<String> queryAllAliveBrokers(String heartbeatPrefix) {
        List<String> alives = new ArrayList<>();
        try {
            List<String> queryNodes = repository.selectAllNodesByPathPrefix(heartbeatPrefix)
                    .stream()
                    .filter(node -> {
                        if (node.getStoreInfo() == null) {
                            return false;
                        }
                        HeartBeatNode heartNode = deserializeHeartBeatNode(node.getStoreInfo());
                        return heartNode != null && heartNode.getAlive() != null && heartNode.getAlive();
                    })
                    .map(leaderLatch -> {
                        String heartBeatNodePath = leaderLatch.getLatchPath();
                        return NodeUtil.getNodeAddress(heartBeatNodePath);
                    })
                    .collect(Collectors.toList());
            alives.addAll(queryNodes);
            return alives;
        } catch (Exception e) {
            LOGGER.error("获取所有节点失败", e);
        }
        return alives;
    }
}
