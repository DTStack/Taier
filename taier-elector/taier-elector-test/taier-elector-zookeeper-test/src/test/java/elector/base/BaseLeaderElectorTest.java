package elector.base;

import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatchListener;
import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatCheckService;
import com.dtstack.taier.elector.core.base.heartbeat.BaseHeartBeatService;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.core.base.leaderlatch.BaseLeaderLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Properties;

/**
 * @description  leader选举测试基类
 * @author changlu
 * @date 2026/1/2 16:18
 */
/**
 * @description  leader选举测试基类
 * @author changlu
 * @date 2026/1/2 16:18
 */
public abstract class BaseLeaderElectorTest {

    protected static final Logger log = LoggerFactory.getLogger(BaseLeaderElectorTest.class);

    private static final String latchPath = "/engine/leaderLatch";

    /**
     *
     * @param localAddress String
     * @return void
     */
    public void startLeaderLatchAndHeartBeat(Properties properties, String localAddress, HeartBeatCheckSetting heartBeatCheckSetting) throws Exception {
        // 开始发起心跳
        BaseHeartBeatService baseHeartBeatService = getBaseHeartBeatService(properties);
        baseHeartBeatService.startSendHeartBeat(localAddress, heartBeatCheckSetting.getDefaultHeartBeatPath());

        // 开始选举leader
        BaseLeaderLatch baseLeaderLatch = getBaseLeaderLatch(properties);
        final BaseHeartBeatCheckService heartBeatCheckService = getBaseHeartBeatCheckService(properties);

        baseLeaderLatch.addListener(new ILeaderLatchListener() {
            @Override
            public void isLeader() {
                log.info("nodeaddress: {}, I am the leader now.", localAddress);
                // master节点则进行启动心跳检测服务
                heartBeatCheckService.start(latchPath, heartBeatCheckSetting);
            }

            @Override
            public void notLeader() {
                log.info("nodeaddress: {}, I am not the leader.", localAddress, localAddress);

                if (heartBeatCheckService != null) {
                    heartBeatCheckService.stop();
                }
            }
        });

        LeaderLatchConfig leaderLatchConfig = LeaderLatchConfig.builder()
                .latchPath(latchPath)
                .localAddress(localAddress)
                .build();


        baseLeaderLatch.start(leaderLatchConfig);
    }

    public abstract BaseLeaderLatch getBaseLeaderLatch(Properties properties) throws Exception;

    public abstract BaseHeartBeatCheckService getBaseHeartBeatCheckService(Properties properties) throws Exception;

    public abstract BaseHeartBeatService getBaseHeartBeatService(Properties properties) throws Exception;
}
