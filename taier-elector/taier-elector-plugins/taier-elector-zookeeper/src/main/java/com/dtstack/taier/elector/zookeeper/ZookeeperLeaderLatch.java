package com.dtstack.taier.elector.zookeeper;

import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.leaderlatch.BaseLeaderLatch;
import com.dtstack.taier.elector.core.exception.LeaderElectorException;
import com.dtstack.taier.elector.zookeeper.util.ZkUtil;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.recipes.leader.LeaderLatch;
import org.apache.curator.framework.recipes.leader.LeaderLatchListener;
import org.apache.curator.framework.state.ConnectionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * @description  基于zookeeper的leaderLatch
 * @author changlu
 * @date 2025/12/31 17:46
 */
public class ZookeeperLeaderLatch extends BaseLeaderLatch {

    private static final Logger log = LoggerFactory.getLogger(ZookeeperLeaderLatch.class);

    private ZookeeperELectorDTO zookeeperELectorDTO;

    // 定时监测任务
    private ScheduledExecutorService scheduler;

    // curator中的 LeaderLatch 实例
    private LeaderLatch latch;
    // zk客户端
    private CuratorFramework zkClient;

    @Override
    public void init(Properties properties) throws Exception {
        this.zookeeperELectorDTO = PublicUtil.jsonStrToObject(
                PublicUtil.objToString(properties), ZookeeperELectorDTO.class);

        String zkNodeAddress = zookeeperELectorDTO.getZkNodeAddress();
        // 初始化
        this.zkClient = ZkUtil.createZkClient(zkNodeAddress);
        this.zkClient.start();
    }

    @Override
    protected void initStart(LeaderLatchConfig leaderLatchConfig) {
        // 创建调度器用于监控和重连
        scheduler = Executors.newSingleThreadScheduledExecutor();

        // 初始化 LeaderLatch
        initializeLeaderLatch(this.latchPath, this.localAddress);

        // 启动状态监控
        scheduler.scheduleWithFixedDelay(this::monitorStatus, 10, 10, TimeUnit.SECONDS);
    }

    @Override
    public void tryBecomeLeader() {
        // 无需实现，Curator的LeaderLatch会自动处理选举过程
    }

    @Override
    public void doClose(String latchPath, String localAddress) {
        log.info("[LeaderLatch-{}] Stopping leader election service...", localAddress);

        if (scheduler != null) {
            scheduler.shutdownNow();
        }

        if (latch != null) {
            try {
                latch.close();
                log.info("[LeaderLatch-{}] LeaderLatch closed.", localAddress);
            } catch (IOException e) {
                log.error("[LeaderLatch-{}] Failed to close LeaderLatch.", localAddress, e);
                throw new LeaderElectorException(String.format("latch close failed! localAddress: %s", localAddress), e);
            }
        }

        log.info("[LeaderLatch-{}] Leader election service stopped successfully.", localAddress);
    }

    private void initializeLeaderLatch(String latchPath, String localAddress){
        // 关闭旧的 latch（如果存在）
        if (latch != null) {
            try {
                latch.close();
            } catch (Exception e) {
                log.warn("[LeaderLatch-{}] Error closing old latch, continue with new one.", localAddress, e);
            }
        }

        // 创建新的 curator中的 LeaderLatch（主从选举框架）
        latch = new LeaderLatch(zkClient, latchPath, localAddress);
        log.info("[LeaderLatch-{}] New LeaderLatch created for path: {}", localAddress, latchPath);

        // 添加连接状态监听器
        zkClient.getConnectionStateListenable().addListener((client, newState) -> {
            log.info("[LeaderLatch-{}] Zookeeper connection state changed to: {}", localAddress, newState);
            handleConnectionStateChange(newState);
        });

        // 添加主从选举监听器
        latch.addListener(new LeaderLatchListener() {
            @Override
            public void isLeader() {
                log.info("[LeaderLatch-{}] ✅ Triggered isLeader callback.", localAddress);
                becomeLeader();
            }

            @Override
            public void notLeader() {
                log.info("[LeaderLatch-{}] 🔄 Triggered notLeader callback.", localAddress);
                becomeFollower();
            }
        });

        // 启动 LeaderLatch
        try {
            latch.start();
            log.info("[LeaderLatch-{}] LeaderLatch started successfully, waiting for election...", localAddress);
        } catch (Exception e) {
            log.error("[LeaderLatch-{}] Failed to start LeaderLatch.", localAddress, e);
            throw new LeaderElectorException("latch start error!", e);
        }

    }

    /**
     * 处理zk的连接状态变化
     * @param newState ConnectionState
     * @return void
     */
    private void handleConnectionStateChange(ConnectionState newState) {
        switch (newState) {
            case SUSPENDED:
            case LOST:
                log.warn("[LeaderLatch-{}] Zookeeper connection SUSPENDED, may lose leadership temporarily.", localAddress);
                becomeFollower();
                break;
            case RECONNECTED:
                log.info("[LeaderLatch-{}] 🔗 Zookeeper connection RECONNECTED, rechecking leadership...", localAddress);
                // 重新检查状态
                checkLeadershipStatus();
                break;
            case CONNECTED:
                log.info("[LeaderLatch-{}] Zookeeper CONNECTED successfully.", localAddress);
                break;
            default:
                log.debug("[LeaderLatch-{}] Zookeeper state changed to: {}", localAddress, newState);
        }
    }

    private void checkLeadershipStatus() {
        try {
            if (latch != null) {
                boolean hasLeadership = latch.hasLeadership();
                log.info("[LeaderLatch-{}] Current leadership status: {}", localAddress, hasLeadership ? "LEADER" : "FOLLOWER");

                if (hasLeadership && !isLeader()) {
                    log.warn("[LeaderLatch-{}] State inconsistency: latch says LEADER but internal state is FOLLOWER, correcting...", localAddress);
                    becomeLeader();
                } else if (!hasLeadership && isLeader()) {
                    log.warn("[LeaderLatch-{}] State inconsistency: latch says FOLLOWER but internal state is LEADER, correcting...", localAddress);
                    becomeFollower();
                }
            }
        } catch (Exception e) {
            log.error("[LeaderLatch-{}] Error checking leadership status.", localAddress, e);
        }
    }

    @Override
    public void doBecomeLeader() {
        log.info("[LeaderLatch-{}] 🎉 BECAME LEADER, starting leader tasks...", localAddress);
    }

    @Override
    public void doBecomeFollower() {
        log.info("[LeaderLatch-{}] 👥 BECAME FOLLOWER, stopping leader tasks...", localAddress);
    }

    private void monitorStatus() {
        try {
            log.info("=== 状态监控 ===");
            log.info("运行状态: 运行中");
            log.info("主节点状态: {}", isLeader() ? "是主节点" : "是从节点");
            log.info("Zookeeper 连接: {}", zkClient.getZookeeperClient().isConnected() ? "已连接" : "未连接");

            if (latch != null) {
                log.info("LeaderLatch 状态: {}", latch.getState());
                log.info("参与选举的节点数: {}", latch.getParticipants().size());

                // 打印所有参与者
                latch.getParticipants().forEach(participant -> {
                    boolean isLeader = false;
                    try {
                        isLeader = participant.getId().equals(latch.getLeader().getId());
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                    log.info("  - {} {}", participant.getId(), isLeader ? "(主节点)" : "");
                });
            }
            log.info("=== 监控结束 ===");
        } catch (Exception e) {
            log.error("状态监控出错", e);
        }
    }

}
