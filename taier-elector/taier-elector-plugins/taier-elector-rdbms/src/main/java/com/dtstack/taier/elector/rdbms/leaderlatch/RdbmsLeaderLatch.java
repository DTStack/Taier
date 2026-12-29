package com.dtstack.taier.elector.rdbms.leaderlatch;

import com.dtstack.taier.elector.common.config.leaderelector.RdbmsLeaderLatchSetting;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.exception.ElectorClientException;
import com.dtstack.taier.elector.common.util.PublicUtil;
import com.dtstack.taier.elector.core.base.leaderlatch.BaseLeaderLatch;
import com.dtstack.taier.elector.core.util.ThreadExecutorUtil;
import com.dtstack.taier.elector.rdbms.leaderlatch.pojo.LeaderLatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Date;
import java.util.Properties;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 基于关系型数据库的主从选举框架抽象类
 *
 * @author changlu
 * @date 2025/12/17 23:40
 */
public abstract class RdbmsLeaderLatch extends BaseLeaderLatch {

    private static final Logger log = LoggerFactory.getLogger(RdbmsLeaderLatch.class);

    // 配置参数（可调整）
    private RdbmsLeaderLatchSetting leaderLatchSetting = RdbmsLeaderLatchSetting.builder().build();

    // 线程池
    private ScheduledExecutorService refreshScheduler;
    private ScheduledExecutorService checkScheduler;

    // 主节点刷新任务
    private Runnable refreshTask;
    // 从节点检查任务
    private Runnable checkTask;

    // ==================== 需要子类实现的抽象方法 ====================

    /**
     * 需要实现删除过期的leaders记录
     * @param latchPath String
     * @return boolean
     */
    protected abstract boolean deleteExpiredLeaders(String latchPath);

    /**
     * 获取有效的记录
     * @param latchPath String
     * @return boolean
     */
    protected abstract LeaderLatch selectValidLeader(String latchPath);

    /**
     * 插入新纪录
     * @param newLeader 新纪录
     * @return boolean
     */
    protected abstract boolean insertLeader(LeaderLatch newLeader);

    /**
     * 更新过期时间
     * @param latchPath String
     * @param newExpireTime Date
     * @param nodeIp String
     */
    protected abstract boolean updateExpireTime(String latchPath, Date newExpireTime, String nodeIp);

    /**
     * 删除leader记录
     * @param latchPath String
     * @param nodeIp String
     * @return boolean
     */
    protected abstract boolean deleteLeader(String latchPath, String nodeIp);

    // ==================== 需要子类实现的抽象方法 ====================


    @Override
    protected void initStart(LeaderLatchConfig leaderLatchConfig) {
        // 初始化leaderLatchSetting配置
        Properties properties = leaderLatchConfig.getProperties();
        if (properties != null && !properties.isEmpty()) {
            try {
                this.leaderLatchSetting = PublicUtil.jsonStrToObject(
                        PublicUtil.objToString(properties), RdbmsLeaderLatchSetting.class);
            } catch (IOException e) {
                throw new ElectorClientException(String.format("class: %s initStart error!", this.getClass().getName()));
            }
        }

        // 初始化线程池
        this.refreshScheduler = ThreadExecutorUtil.createRefreshTaskScheduler();
        this.checkScheduler = ThreadExecutorUtil.createCheckScheduler();
    }

    /**
     * 尝试获取领导权
     */
    @Override
    public boolean acquireLeadership() {
        try {
            log.info("[{}] latchPath={}, localAddress={} - Cleaning expired leaders",
                    getClass().getSimpleName(), latchPath, localAddress);
            // 清理过期记录
            deleteExpiredLeaders(latchPath);

            // 检查是否已有有效的主节点
            LeaderLatch existingLeader = selectValidLeader(latchPath);
            if (existingLeader != null) {
                log.info("[{}] latchPath={}, localAddress={} - Leader already exists: {}",
                        getClass().getSimpleName(), latchPath, localAddress, existingLeader.getNodeIp());
                return false;
            }

            // 尝试插入新的主节点记录
            LeaderLatch newLeader = new LeaderLatch();
            newLeader.setLatchPath(latchPath);
            newLeader.setNodeIp(localAddress);
            newLeader.setStoreInfo("Leader node");
            newLeader.setExpireTime(new Date(System.currentTimeMillis() + leaderLatchSetting.getInitExpireTimeMs()));

            boolean success = insertLeader(newLeader);

            if (success) {
                log.info("[{}] latchPath={}, localAddress={} - Successfully became leader",
                        getClass().getSimpleName(), latchPath, localAddress);
                return true;
            } else {
                log.info("[{}] latchPath={}, localAddress={} - Failed to become leader, insert failed",
                        getClass().getSimpleName(), latchPath, localAddress);
                return false;
            }
        } catch (Exception e) {
            log.error("[{}] latchPath={}, localAddress={} - Failed to acquire leadership",
                    getClass().getSimpleName(), latchPath, localAddress, e);
            return false;
        }
    }

    @Override
    public void doBecomeLeader() {
        log.info("[{}] latchPath={}, localAddress={} - Starting leader tasks",
                getClass().getSimpleName(), latchPath, localAddress);

        // 停止检查任务
        stopCheckTask();

        // 间隔时间进行续期
        startRefreshTask();
    }

    @Override
    public void doBecomeFollower() {
        log.info("[{}] latchPath={}, localAddress={} - Starting follower tasks",
                getClass().getSimpleName(), latchPath, localAddress);

        // 停止刷新任务
        stopRefreshTask();

        // 启动检查任务
        startCheckTask();
    }

    /**
     * 启动检查任务
     */
    private void startCheckTask() {
        if (checkTask == null) {
            checkTask = this::checkLeadership;
            checkScheduler.scheduleAtFixedRate(checkTask,
                    leaderLatchSetting.getCheckIntervalMs(), leaderLatchSetting.getCheckIntervalMs(), TimeUnit.MILLISECONDS);
            log.info("[{}] latchPath={}, localAddress={} - Check task started, interval={}ms",
                    getClass().getSimpleName(), latchPath, localAddress, leaderLatchSetting.getCheckIntervalMs());
        }
    }

    /**
     * 启动刷新任务
     */
    private void startRefreshTask() {
        if (refreshTask == null) {
            refreshTask = this::refreshExpireTime;
            refreshScheduler.scheduleAtFixedRate(
                    this.refreshTask,
                    leaderLatchSetting.getRefreshIntervalMs(),
                    leaderLatchSetting.getCheckIntervalMs(),
                    TimeUnit.MILLISECONDS
            );
            log.info("[{}] latchPath={}, localAddress={} - Refresh task started, interval={}ms",
                    getClass().getSimpleName(), latchPath, localAddress, leaderLatchSetting.getRefreshIntervalMs());
        }
    }

    /**
     * 停止刷新任务
     */
    private void stopRefreshTask() {
        if (refreshScheduler != null) {
            // 状态变更，立即停止，不等待任务完成
            refreshScheduler.shutdownNow();

            // 重新创建线程池供后续使用
            refreshScheduler = ThreadExecutorUtil.createRefreshTaskScheduler();
            refreshTask = null;

            log.info("[{}] latchPath={}, localAddress={} - Refresh task stopped",
                    getClass().getSimpleName(), latchPath, localAddress);
        }
    }

    /**
     * 停止检查任务
     */
    private void stopCheckTask() {
        if (checkScheduler != null) {
            checkScheduler.shutdownNow();  // 立即停止
            checkScheduler = ThreadExecutorUtil.createCheckScheduler();
            checkTask = null;
            log.info("[{}] latchPath={}, localAddress={} - Check task stopped",
                    getClass().getSimpleName(), latchPath, localAddress);
        }
    }

    /**
     * 检查领导权
     */
    private void checkLeadership() {
        try {
            if (!isRunning()) {
                return;
            }

            // 获取当前是否有主节点
            LeaderLatch leader = this.selectValidLeader(latchPath);

            if (leader == null) {
                // 没有主节点，尝试成为主节点
                log.info("[{}] latchPath={}, localAddress={} - No leader found, attempting election",
                        getClass().getSimpleName(), latchPath, localAddress);
                tryBecomeLeader();
            } else if (localAddress.equals(leader.getNodeIp())) {
                // 自己仍然是主节点
                if (!isLeader()) {
                    log.warn("[{}] latchPath={}, localAddress={} - DB shows we are leader but local state is not, correcting",
                            getClass().getSimpleName(), latchPath, localAddress);
                    becomeLeader();
                }
            } else {
                // 当前其他节点是leader情况
                // 自己本身如果是leader，则进行切换从
                if (isLeader()) {
                    log.warn("[{}] latchPath={}, localAddress={} - DB shows other node is leader but local state is leader, correcting",
                            getClass().getSimpleName(), latchPath, localAddress);
                    becomeFollower();
                } else {
                    // 正常从节点状态，更新本地状态
                    log.info("[{}] latchPath={}, localAddress={} - Current leader is: {}",
                            getClass().getSimpleName(), latchPath, localAddress, leader.getNodeIp());
                }
            }
        } catch (Exception e) {
            log.error("[{}] latchPath={}, localAddress={} - Error checking leadership",
                    getClass().getSimpleName(), latchPath, localAddress, e);
        }
    }

    /**
     * master节点续期操作
     */
    private void refreshExpireTime() {
        if (!isLeader() || !isRunning()) {
            return;
        }

        try {
            // 1. 查询当前主节点记录
            LeaderLatch currentLeader = this.selectValidLeader(latchPath);

            if (currentLeader == null || !localAddress.equals(currentLeader.getNodeIp())) {
                log.info("[{}] latchPath={}, localAddress={} - No valid leader found or not current leader, may have lost leadership",
                        getClass().getSimpleName(), latchPath, localAddress);
                becomeFollower();
                return;
            }

            // 2. 检查剩余时间是否小于等于阈值
            Date currentExpireTime = currentLeader.getExpireTime();
            if (currentExpireTime == null) {
                log.warn("[{}] latchPath={}, localAddress={} - Expire time is null, skipping refresh",
                        getClass().getSimpleName(), latchPath, localAddress);
                return;
            }

            long currentTimeMs = System.currentTimeMillis();
            long remainingTimeMs = currentExpireTime.getTime() - currentTimeMs;
            log.info("[{}] latchPath={}, localAddress={} - Current expire time: {}, remaining: {}ms",
                    getClass().getSimpleName(), latchPath, localAddress, currentExpireTime, remainingTimeMs);

            // 如果剩余时间大于阈值，跳过本次续期
            if (remainingTimeMs > leaderLatchSetting.getRemainExpireTimeMs()) {
                log.info("[{}] latchPath={}, localAddress={} - Skip refresh, remaining time {}ms > threshold {}ms",
                        getClass().getSimpleName(), latchPath, localAddress, remainingTimeMs, leaderLatchSetting.getRemainExpireTimeMs());
                return;
            }

            Date newExpireTime = new Date(System.currentTimeMillis() + leaderLatchSetting.getRefreshExtensionTimeMs());

            // 3、尝试进行续期
            boolean success = this.updateExpireTime(latchPath, newExpireTime, localAddress);

            if (success) {
                log.info("[{}] latchPath={}, localAddress={} - Successfully refreshed expire time",
                        getClass().getSimpleName(), latchPath, localAddress);
            } else {
                log.info("[{}] latchPath={}, localAddress={} - Failed to refresh expire time, may have lost leadership",
                        getClass().getSimpleName(), latchPath, localAddress);
                becomeFollower();
            }
        } catch (Exception e) {
            log.error("[{}] latchPath={}, localAddress={} - Error refreshing expire time",
                    getClass().getSimpleName(), latchPath, localAddress, e);
            becomeFollower();
        }
    }

    /**
     * 清除自身的这个leaderPath
     */
    public void removeLeaderPath() {
        try {
            log.error("[{}] latchPath={}, localAddress={} - Error refreshing expire time",
                    getClass().getSimpleName(), latchPath, localAddress);
            this.deleteLeader(latchPath, localAddress);

            // 更新本地状态
            if (isLeader()) {
                stopRefreshTask();
            }
        } catch (Exception e) {
            log.error("[{}] latchPath={}, localAddress={} - Error removing node",
                    getClass().getSimpleName(), latchPath, localAddress, e);
        }
    }

    @Override
    public void doClose(String latchPath, String localAddress) {
        log.info("[{}] latchPath={}, localAddress={} - Closing",
                getClass().getSimpleName(), latchPath, localAddress);

        // 如果是主节点，删除记录 & 关闭刷新续期任务
        if (isLeader()) {
            removeLeaderPath();
        }

        // 确保资源关闭
        stopCheckTask();
        stopRefreshTask();
        log.info("[{}] latchPath={}, localAddress={} - Closed successfully",
                getClass().getSimpleName(), latchPath, localAddress);
    }
}
