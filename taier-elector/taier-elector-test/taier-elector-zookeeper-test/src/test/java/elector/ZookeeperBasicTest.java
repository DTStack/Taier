package elector;

import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatCheckService;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatService;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.core.base.leaderlatch.BaseLeaderLatch;
import com.dtstack.taier.elector.zookeeper.ZookeeperHeartBeatCheckService;
import com.dtstack.taier.elector.zookeeper.ZookeeperHeartBeatService;
import com.dtstack.taier.elector.zookeeper.ZookeeperLeaderLatch;
import elector.base.BaseLeaderElectorTest;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Properties;

/**
 * @description  zookeeper综合案例
 * @author changlu
 * @date 2026/1/2 16:18
 */
public class ZookeeperBasicTest extends BaseLeaderElectorTest {

    protected static final Logger log = LoggerFactory.getLogger(ZookeeperBasicTest.class);

    private static final ZookeeperELectorDTO zookeeperELectorDTO;
    private static final Properties properties;

    static {
        zookeeperELectorDTO = ZookeeperELectorDTO.builder()
                .zkNodeAddress("127.0.0.1:2181").build();
        properties = zookeeperELectorDTO.toProperties();
    }

    @Test
    public void test01() throws Exception {
        String nodeIp = "127.0.0.1:8090";
        HeartBeatCheckSetting heartBeatCheckSetting = HeartBeatCheckSetting.builder()
                .defaultHeartBeatPath(new DefaultHeartBeatPath("/changlu/brokers"))
                .build();
        startLeaderLatchAndHeartBeat(properties, nodeIp, heartBeatCheckSetting);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Test
    public void test02() throws Exception {
        String nodeIp = "127.0.0.1:8091";
        HeartBeatCheckSetting heartBeatCheckSetting = HeartBeatCheckSetting.builder()
                .defaultHeartBeatPath(new DefaultHeartBeatPath("/changlu/brokers"))
                .build();
        startLeaderLatchAndHeartBeat(properties, nodeIp, heartBeatCheckSetting);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Test
    public void test03() throws Exception {
        String nodeIp = "127.0.0.1:8092";

        HeartBeatCheckSetting heartBeatCheckSetting = HeartBeatCheckSetting.builder()
                .defaultHeartBeatPath(new DefaultHeartBeatPath("/changlu/brokers"))
                .build();
        startLeaderLatchAndHeartBeat(properties, nodeIp, heartBeatCheckSetting);

        Thread.sleep(60 * 60 * 1000); // 等待60分钟观察选举过程
    }

    @Override
    public BaseLeaderLatch getBaseLeaderLatch(Properties properties) throws Exception {
        ZookeeperLeaderLatch zookeeperLeaderLatch = new ZookeeperLeaderLatch();
        zookeeperLeaderLatch.init(properties);
        return zookeeperLeaderLatch;
    }

    @Override
    public BaseHeartBeatCheckService getBaseHeartBeatCheckService(Properties properties) throws Exception {
        ZookeeperHeartBeatCheckService zookeeperHeartBeatCheckService = new ZookeeperHeartBeatCheckService();
        zookeeperHeartBeatCheckService.init(properties);
        return zookeeperHeartBeatCheckService;
    }

    @Override
    public BaseHeartBeatService getBaseHeartBeatService(Properties properties) throws Exception {
        ZookeeperHeartBeatService zookeeperHeartBeatService = new ZookeeperHeartBeatService();
        zookeeperHeartBeatService.init(properties);
        return zookeeperHeartBeatService;
    }
}
