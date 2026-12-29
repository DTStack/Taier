package elector;

import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatCheckService;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatService;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.core.base.leaderlatch.BaseLeaderLatch;
import com.dtstack.taier.elector.mysql.MysqlHeartBeatCheckService;
import com.dtstack.taier.elector.mysql.MysqlHeartBeatService;
import com.dtstack.taier.elector.mysql.MysqlLeaderLatch;
import elector.base.BaseLeaderElectorTest;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Properties;

/**
 * @description  mysql综合案例
 * @author changlu
 * @date 2026/1/2 16:18
 */
public class MysqlLBasicTest extends BaseLeaderElectorTest {

    protected static final Logger log = LoggerFactory.getLogger(MysqlLBasicTest.class);

//    private DataSource dataSource;
//    private JdbcMysqlLeaderLatchRepository repository;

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


    @Test
    public void test01() throws Exception {
        String nodeIp = "127.0.0.1:8090";
        DefaultHeartBeatPath defaultHeartBeatPath = new DefaultHeartBeatPath("/changlu/brokers");
        startLeaderLatchAndHeartBeat(mysqlElectorDTO.toProperties(), nodeIp, defaultHeartBeatPath);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Test
    public void test02() throws Exception {
        String nodeIp = "127.0.0.1:8091";
        DefaultHeartBeatPath defaultHeartBeatPath = new DefaultHeartBeatPath("/changlu/brokers");
        startLeaderLatchAndHeartBeat(mysqlElectorDTO.toProperties(), nodeIp, defaultHeartBeatPath);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Test
    public void test03() throws Exception {
        String nodeIp = "127.0.0.1:8092";
        DefaultHeartBeatPath defaultHeartBeatPath = new DefaultHeartBeatPath("/changlu/brokers");
        startLeaderLatchAndHeartBeat(mysqlElectorDTO.toProperties(), nodeIp, defaultHeartBeatPath);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Override
    public BaseLeaderLatch getBaseLeaderLatch(Properties properties) throws Exception {
        MysqlLeaderLatch mysqlLeaderLatch = new MysqlLeaderLatch();
        mysqlLeaderLatch.init(properties);
        return mysqlLeaderLatch;
    }

    @Override
    public BaseHeartBeatCheckService getBaseHeartBeatCheckService(Properties properties) throws Exception {
        MysqlHeartBeatCheckService mysqlHeartBeatCheckService = new MysqlHeartBeatCheckService();
        mysqlHeartBeatCheckService.init(properties);
        return mysqlHeartBeatCheckService;
    }

    @Override
    public BaseHeartBeatService getBaseHeartBeatService(Properties properties) throws Exception {
        MysqlHeartBeatService mysqlHeartBeatService = new MysqlHeartBeatService();
        mysqlHeartBeatService.init(properties);
        return mysqlHeartBeatService;
    }
}
