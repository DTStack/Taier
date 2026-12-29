package com.dtstack.taier.elector.mysql;

import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatCheckService;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.util.NodeUtil;
import com.dtstack.taier.elector.mysql.dao.MysqlLeaderLatchRepository;
import com.dtstack.taier.elector.mysql.util.MysqlRepositoryFactory;
import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * MySQL实现的心跳检测服务
 */
public class MysqlHeartBeatCheckService extends BaseHeartBeatCheckService {

    private MysqlLeaderLatchRepository repository;

    @Override
    public void init(Properties properties) throws Exception {
        MysqlElectorDTO mysqlElectorDTO = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(properties), MysqlElectorDTO.class);
        this.repository = MysqlRepositoryFactory.buildMysqlRepository(mysqlElectorDTO);
    }

    @Override
    protected List<String> queryAllBrokers(String heartbeatPrefix) {
        try {
            List<String> res = new ArrayList<>();
            List<LeaderLatch> leaderLatches = repository.selectAllNodesByPathPrefix(heartbeatPrefix);
            if (CollectionUtils.isEmpty(leaderLatches)) {
                return res;
            }
            return leaderLatches.stream()
                    // 读取路径中的节点地址
                    .map(leaderLatch -> NodeUtil.getNodeAddress(leaderLatch.getLatchPath()))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            LOGGER.error("获取所有节点失败", e);
            return new ArrayList<>();
        }
    }

    @Override
    protected HeartBeatNode getHeartBeatNode(String nodePath) {
        try {
            LeaderLatch record = repository.selectValidLeader(nodePath);
            if (record == null || record.getStoreInfo() == null) {
                return null;
            }
            return deserializeHeartBeatNode(record.getStoreInfo());
        } catch (Exception e) {
            LOGGER.error("获取节点心跳数据失败: {}", nodePath, e);
            return null;
        }
    }

    @Override
    protected void updateDisableHeartBeat(String nodePath, HeartBeatNode currentNode, HeartBeatNode needSetDisableNode) {
        String nodeIp = extractNodeIp(nodePath);
        String storeInfo = serializeHeartBeatNode(needSetDisableNode);
        repository.updateStoreInfo(nodePath, nodeIp, storeInfo);
    }
}
