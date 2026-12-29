package com.dtstack.taier.elector.client;

import com.dtstack.taier.elector.common.config.leaderelector.RdbmsLeaderLatchSetting;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.source.ElectorSourceType;
import org.junit.Test;

/**
 * @description  mysql数据源主从选举框架
 * @author changlu
 * @date 2026/2/20 10:39
 */
public class MysqlElectorClientTest extends BaseElectorClientTest {

    // 修改这里的数据库配置为你本地的MySQL
    private static final String JDBC_URL = "jdbc:mysql://127.0.0.1:3306/test?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai";
    private static final String USERNAME = "root";
    private static final String PASSWORD = System.getenv().getOrDefault("TAIER_TEST_MYSQL_PASSWORD", "");
    private static final String TABLE_NAME = "test_leader_latch";

    // mysql elector 数据源信息
    private static final MysqlElectorDTO mysqlElectorDTO = MysqlElectorDTO.builder()
            .url(JDBC_URL)
            .username(USERNAME)
            .password(PASSWORD)
            .tableName(TABLE_NAME).build();

    @Override
    public IElectorSource getIElectorSource() {
        return mysqlElectorDTO;
    }

    @Override
    public ElectorSourceType getElectorSourceType() {
        return ElectorSourceType.MySQL;
    }

    @Test
    public void testMysql_01() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8090";

        RdbmsLeaderLatchSetting setting = RdbmsLeaderLatchSetting.builder()
                .remainExpireTimeMs(30 * 1000)
                .build();

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .settings(setting.toProperties())
                .build();

        MysqlElectorClientTest mysqlClientTest = new MysqlElectorClientTest();
        mysqlClientTest.startLeaderLatch(leaderLatchConfig);


        Thread.sleep(500 * 1000);
    }

    @Test
    public void testMysql_02() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8091";

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .build();

        MysqlElectorClientTest mysqlClientTest = new MysqlElectorClientTest();
        mysqlClientTest.startLeaderLatch(leaderLatchConfig);

        Thread.sleep(500 * 1000);
    }

    @Test
    public void testMysql_03() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8092";

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .build();

        MysqlElectorClientTest mysqlClientTest = new MysqlElectorClientTest();
        mysqlClientTest.startLeaderLatch(leaderLatchConfig);

        Thread.sleep(500 * 1000);
    }
}
