package com.dtstack.taier.elector.mysql.dao;

import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;

import java.util.Date;
import java.util.List;

/**
 * MySQL存储层接口
 */
public interface MysqlLeaderLatchRepository {

    /**
     * 尝试插入领导节点记录
     */
    boolean insertLeader(LeaderLatch leaderLatch);

    /**
     * 根据路径查询有效的主节点
     */
    LeaderLatch selectValidLeader(String latchPath);

    /**
     * 根据路径和节点IP删除记录
     */
    boolean deleteLeader(String latchPath, String nodeIp);

    /**
     * 根据路径更新过期时间
     */
    boolean updateExpireTime(String latchPath, Date newExpireTime, String nodeIp);

    /**
     * 根据路径和节点IP更新存储信息
     */
    boolean updateStoreInfo(String latchPath, String nodeIp, String storeInfo);

    /**
     * 根据ID更新领导节点所有信息
     */
    boolean updateById(LeaderLatch leaderLatch);

    /**
     * 删除过期记录
     */
    int deleteExpiredLeaders(String latchPath);

    /**
     * 检查表是否存在，不存在则创建
     */
    void checkAndCreateTable();

    /**
     * 根据路径前缀查询所有节点
     * @param pathPrefix 路径前缀
     * @return 节点列表
     */
    List<LeaderLatch> selectAllNodesByPathPrefix(String pathPrefix);
}
