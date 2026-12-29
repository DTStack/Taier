package com.dtstack.taier.elector.client;

import com.dtstack.taier.elector.common.client.heartbeat.IFailoverListener;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatch;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatchListener;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.source.ElectorSourceType;

public class ClientTest {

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

    public static void main(String[] args) throws InterruptedException {

    }

}
