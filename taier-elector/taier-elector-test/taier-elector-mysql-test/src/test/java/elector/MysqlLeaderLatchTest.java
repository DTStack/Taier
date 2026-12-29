package elector;

import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatchListener;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.mysql.MysqlLeaderLatch;
import com.dtstack.taier.elector.mysql.dao.JdbcMysqlLeaderLatchRepository;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

public class MysqlLeaderLatchTest {

    private static final Logger log = LoggerFactory.getLogger(MysqlLeaderLatchTest.class);

    private DataSource dataSource;
    private JdbcMysqlLeaderLatchRepository repository;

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

//    @Before
//    public void setUp() throws Exception {
//        log.info("=== 准备测试环境 ===");
//        log.info("数据库连接: " + JDBC_URL);
//
//        // 1. 创建MySQL数据源
//        dataSource = new DriverManagerDataSource(JDBC_URL, USERNAME, PASSWORD);
//
//        // 2. 创建Repository
//        repository = new JdbcMysqlLeaderLatchRepository(dataSource, TABLE_NAME);
//
//        log.info("测试表已准备: " + TABLE_NAME);
//    }

    /**
     * 测试1: 单个节点选举
     */
    @Test
    public void testSingleNode() throws Exception {
        log.info("\n=== 测试1: 单个节点选举 ===");

        String latchPath = "/engine/leaderLatch";
        String localAddress = "127.0.0.1:8080";

        // 创建LeaderLatch实例
        MysqlLeaderLatch latch = new MysqlLeaderLatch();
        latch.init(mysqlElectorDTO.toProperties());

        // 添加监听器
        latch.addListener(new ILeaderLatchListener() {
            @Override
            public void isLeader() {
                log.info("nodeaddress: {}, I am the leader now.", localAddress);
            }

            @Override
            public void notLeader() {
                log.info("nodeaddress: {}, I am not the leader.", localAddress);
            }
        });

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(localAddress)
                .build();

        // 启动选举
        latch.start(leaderLatchConfig);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }


}
