package com.dtstack.taier.elector.client;

import com.dtstack.taier.elector.common.client.heartbeat.IFailoverListener;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatch;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatchListener;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.source.ElectorSourceType;

/**
 * @description  elector选举基类
 * @author changlu
 * @date 2026/2/20 10:34
 */
public abstract class BaseElectorClientTest {

    public void startLeaderLatch(LeaderLatchConfig leaderLatchConfig) {
        String nodeIp = leaderLatchConfig.getLocalAddress();

        // 初始化plugindir
        initPluginDir();

        IElectorSource iElectorSource = getIElectorSource();
        ElectorSourceType electorSourceType = getElectorSourceType();

        // 初始化leaderlatch
        ILeaderLatch leaderLatch = ElectorClientCache.getLeaderLatch(electorSourceType.getPluginName(), iElectorSource);
        // 初始化心跳业务层
        IHeartBeatService heartBeatService = ElectorClientCache.getHeartBeatService(electorSourceType.getPluginName(), iElectorSource);
        heartBeatService.startSendHeartBeat(nodeIp, new DefaultHeartBeatPath());

        // 初始化心跳检测器
        IHeartBeatCheckService heartBeatCheckService = ElectorClientCache.getHeartBeatCheckService(electorSourceType.getPluginName(), iElectorSource);

        leaderLatch.addListener(new ILeaderLatchListener() {
            @Override
            public void isLeader() {
                System.out.println("i am leader, nodeIp:" + nodeIp);
                heartBeatCheckService.addFailoverListener(new IFailoverListener() {
                    @Override
                    public void executeFailover(String nodeIp) {
                        System.out.println("进行容灾处理逻辑！！！localaddress: " + nodeIp);
                    }

                    @Override
                    public String getName() {
                        return IFailoverListener.super.getName();
                    }
                });
                heartBeatCheckService.start(nodeIp,
                        HeartBeatCheckSetting.builder()
                                .outageThreshold(3)
                                .build()
                );
            }

            @Override
            public void notLeader() {
                System.out.println("i am not leader，localaddress：" + nodeIp);
            }
        });


        leaderLatch.start(leaderLatchConfig);
    }

    protected void initPluginDir() {
        ElectorClientCache.setPluginDir(System.getProperty("elector.pluginLibs.path",
                "../../taier-elector-plugins/pluginLibs"));
    }

    public abstract IElectorSource getIElectorSource();

    public abstract ElectorSourceType getElectorSourceType();
}
