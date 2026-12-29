package com.dtstack.taier.elector.mysql;

import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.mysql.dao.MysqlLeaderLatchRepository;
import com.dtstack.taier.elector.mysql.util.MysqlRepositoryFactory;
import com.dtstack.taier.elector.rdbms.leaderlatch.RdbmsLeaderLatch;
import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;
import java.util.Properties;
/**
 * @description  基于mysql的主从选举框架 【基于rdbms实现的一套轻量级的leaderlatch】
 * @author changlu
 * @date 2025/12/17 23:40
 */
public class MysqlLeaderLatch2 extends RdbmsLeaderLatch {

    private static final Logger log = LoggerFactory.getLogger(MysqlLeaderLatch2.class);

    private MysqlElectorDTO mysqlElectorDTO;
    private MysqlLeaderLatchRepository repository;

    @Override
    public void init(Properties properties) throws Exception {
        this.mysqlElectorDTO = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(properties), MysqlElectorDTO.class);
        this.repository = MysqlRepositoryFactory.buildMysqlRepository(this.mysqlElectorDTO);
    }

    @Override
    protected boolean deleteExpiredLeaders(String latchPath) {
        // 清理过期记录
        return repository.deleteExpiredLeaders(latchPath) > 0;
    }

    @Override
    protected LeaderLatch selectValidLeader(String latchPath) {
        return repository.selectValidLeader(latchPath);
    }

    @Override
    protected boolean insertLeader(LeaderLatch newLeader) {
        return repository.insertLeader(newLeader);
    }

    @Override
    protected boolean updateExpireTime(String latchPath, Date newExpireTime, String nodeIp) {
        return repository.updateExpireTime(latchPath, newExpireTime, nodeIp);
    }

    @Override
    protected boolean deleteLeader(String latchPath, String nodeIp) {
        return repository.deleteLeader(latchPath, nodeIp);
    }
}
