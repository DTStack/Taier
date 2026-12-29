package com.dtstack.taier.elector.client;

import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.source.ElectorSourceType;
import org.junit.Test;

/**
 * @description  zookeeper主从选举框架实现
 * @author changlu
 * @date 2026/2/20 10:39
 */
public class ZookeeperElectorClientTest extends BaseElectorClientTest {

    private String zkNodeAddress = "127.0.0.1:2181";
    private ZookeeperELectorDTO zookeeperELectorDTO = ZookeeperELectorDTO.builder()
            .zkNodeAddress(zkNodeAddress).build();


    @Override
    public IElectorSource getIElectorSource() {
        return zookeeperELectorDTO;
    }

    @Override
    public ElectorSourceType getElectorSourceType() {
        return ElectorSourceType.Zookeeper;
    }

    @Test
    public void test_01() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8090";

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .build();

        ZookeeperElectorClientTest zookeeperElectorClientTest = new ZookeeperElectorClientTest();
        zookeeperElectorClientTest.startLeaderLatch(leaderLatchConfig);


        Thread.sleep(500 * 1000);
    }

    @Test
    public void test_02() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8091";

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .build();

        ZookeeperElectorClientTest zookeeperElectorClientTest = new ZookeeperElectorClientTest();
        zookeeperElectorClientTest.startLeaderLatch(leaderLatchConfig);


        Thread.sleep(500 * 1000);
    }

    @Test
    public void test_03() throws InterruptedException {
        String latchPath = "/engine/leaderLatch";
        String nodeIp = "127.0.0.1:8092";

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(nodeIp)
                .build();

        ZookeeperElectorClientTest zookeeperElectorClientTest = new ZookeeperElectorClientTest();
        zookeeperElectorClientTest.startLeaderLatch(leaderLatchConfig);


        Thread.sleep(500 * 1000);
    }
}
