package com.dtstack.taier.elector.mysql.dao;

import com.dtstack.taier.elector.core.exception.LeaderElectorException;
import com.dtstack.taier.elector.mysql.constant.MysqlElectorConstant;
import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * @description  基于mysql实现的持久层
 * @author changlu
 * @date 2025/12/17 23:36
 */
public class JdbcMysqlLeaderLatchRepository implements MysqlLeaderLatchRepository {

    private static final Logger log = LoggerFactory.getLogger(JdbcMysqlLeaderLatchRepository.class);

    private final JdbcTemplate jdbcTemplate;
    private final String tableName;

    public JdbcMysqlLeaderLatchRepository(DataSource dataSource) {
        this(dataSource, MysqlElectorConstant.LEADER_LATCH_TABLE);
    }

    public JdbcMysqlLeaderLatchRepository(DataSource dataSource, String tableName) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.tableName = tableName;
    }

    @Override
    public void checkAndCreateTable() {
        // 1. 先检查表是否存在
        if (isTableExists()) {
            return;
        }

        // 2. 表不存在，创建表
        createTable();
    }

    @Override
    public List<LeaderLatch> selectAllNodesByPathPrefix(String pathPrefix) {
        String sql = "SELECT id, latch_path, node_ip, store_info, expire_time, create_time, modify_time " +
                "FROM " + tableName + " " +
                "WHERE latch_path LIKE CONCAT(?, '%') " +
                "AND (expire_time IS NULL OR expire_time > NOW()) " +
                "AND store_info IS NOT NULL " +
                "ORDER BY create_time ASC";

        try {
            return jdbcTemplate.query(sql, new LeaderNodeRowMapper(), pathPrefix);
        } catch (Exception e) {
            log.error("Failed to select nodes by path prefix: {}", pathPrefix, e);
            return new ArrayList<>();
        }
    }

    private boolean isTableExists() {
        try {
            // 尝试查询表信息
            String sql = "SELECT 1 FROM " + tableName + " LIMIT 1";
            jdbcTemplate.execute(sql);
            return true;
        } catch (Exception e) {
            // 表不存在
            return false;
        }
    }

    private void createTable() {
        String sql = "CREATE TABLE " + tableName + " (" +
                "  id BIGINT PRIMARY KEY AUTO_INCREMENT,\n" +
                "  latch_path VARCHAR(255) NOT NULL COMMENT '选举路径',\n" +
                "  node_ip VARCHAR(128) NOT NULL COMMENT '节点地址',\n" +
                "  store_info longtext COMMENT '存储信息',\n" +
                "  expire_time datetime COMMENT '过期时间，空值表示永不过期',\n" +
                "  create_time datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',\n" +
                "  modify_time datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',\n" +
                "  UNIQUE KEY uk_latch_path (latch_path)\n" +
                ") COMMENT='主从选举表';";

        try {
            jdbcTemplate.execute(sql);
            log.info("Table " + tableName + " created successfully");
        } catch (Exception e) {
            throw new LeaderElectorException("Failed to create table " + tableName, e);
        }
    }

    @Override
    public boolean insertLeader(LeaderLatch leaderLatch) {
        try {
            String sql = "INSERT INTO " + tableName + " (latch_path, node_ip, store_info, expire_time) " +
                    "VALUES (?, ?, ?, ?)";
            int result = jdbcTemplate.update(sql,
                    leaderLatch.getLatchPath(),
                    leaderLatch.getNodeIp(),
                    leaderLatch.getStoreInfo(),
                    leaderLatch.getExpireTime());
            return result > 0;
        } catch (Exception e) {
            // 唯一键冲突，表示记录已存在
            return false;
        }
    }

    @Override
    public LeaderLatch selectValidLeader(String latchPath) {
        String sql = "SELECT id, latch_path, node_ip, store_info, expire_time, create_time, modify_time " +
                "FROM " + tableName + " " +
                "WHERE latch_path = ? " +
                "AND (expire_time IS NULL OR expire_time > NOW()) " +
                "ORDER BY create_time ASC " +
                "LIMIT 1";
        try {
            return jdbcTemplate.queryForObject(sql, new LeaderNodeRowMapper(), latchPath);
        } catch (EmptyResultDataAccessException e) {
            // 查询结果为空，返回null
            return null;
        }
    }

    @Override
    @Transactional
    public boolean updateExpireTime(String latchPath, Date newExpireTime, String nodeIp) {
        String sql = "UPDATE " + tableName + " " +
                "SET expire_time = ?, modify_time = NOW() " +
                "WHERE latch_path = ? " +
                "AND node_ip = ? " +
                "AND (expire_time IS NULL OR expire_time > NOW())";
        int result = jdbcTemplate.update(sql, newExpireTime, latchPath, nodeIp);
        return result > 0;
    }

    @Override
    public boolean updateStoreInfo(String latchPath, String nodeIp, String storeInfo) {
        String sql = "UPDATE " + tableName + " " +
                "SET store_info = ?, modify_time = NOW() " +
                "WHERE latch_path = ? " +
                "AND node_ip = ? " +
                "AND (expire_time IS NULL OR expire_time > NOW())";
        int result = jdbcTemplate.update(sql, storeInfo, latchPath, nodeIp);
        return result > 0;
    }

    @Override
    public boolean updateById(LeaderLatch leaderLatch) {
        String sql = "UPDATE " + tableName + " " +
                "SET latch_path = ?, node_ip = ?, store_info = ?, expire_time = ?, modify_time = NOW() " +
                "WHERE id = ?";
        int result = jdbcTemplate.update(sql,
                leaderLatch.getLatchPath(),
                leaderLatch.getNodeIp(),
                leaderLatch.getStoreInfo(),
                leaderLatch.getExpireTime(),
                leaderLatch.getId());
        return result > 0;
    }

    @Override
    public boolean deleteLeader(String latchPath, String nodeIp) {
        String sql = "DELETE FROM " + tableName + " " +
                "WHERE latch_path = ? AND node_ip = ?";
        int result = jdbcTemplate.update(sql, latchPath, nodeIp);
        return result > 0;
    }

    @Override
    public int deleteExpiredLeaders(String latchPath) {
        String sql = "DELETE FROM " + tableName + " " +
                "WHERE latch_path = ? " +
                "AND expire_time IS NOT NULL " +
                "AND expire_time <= NOW()";
        return jdbcTemplate.update(sql, latchPath);
    }

    private static class LeaderNodeRowMapper implements RowMapper<LeaderLatch> {
        @Override
        public LeaderLatch mapRow(ResultSet rs, int rowNum) throws SQLException {
            LeaderLatch node = new LeaderLatch();
            node.setId(rs.getLong("id"));
            node.setLatchPath(rs.getString("latch_path"));
            node.setNodeIp(rs.getString("node_ip"));
            node.setStoreInfo(rs.getString("store_info"));
            node.setExpireTime(rs.getTimestamp("expire_time"));
            node.setCreateTime(rs.getTimestamp("create_time"));
            node.setModifyTime(rs.getTimestamp("modify_time"));
            return node;
        }
    }
}
