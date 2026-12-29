package com.dtstack.taier.elector.core.base.heartbeat;

import com.dtstack.taier.elector.common.client.heartbeat.IFailoverListener;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.util.NodeUtil;
import com.dtstack.taier.elector.core.util.ThreadExecutorUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * 心跳检测服务抽象基类（通常会去进行搭配master节点来进行健康检查）
 * 支持去进行故障转移
 */
public abstract class BaseHeartBeatCheckService implements IHeartBeatCheckService {

    protected static final Logger LOGGER = LoggerFactory.getLogger(BaseHeartBeatCheckService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    // 默认参数处理
    protected AtomicBoolean running = new AtomicBoolean(false);
    protected String localAddress;

    // 心跳检测配置类
    private HeartBeatCheckSetting heartBeatCheckSetting;
    // 自定义心跳路径实体
    private DefaultHeartBeatPath defaultHeartBeatPath;

    protected ScheduledExecutorService healthCheckExecutorService;
    protected final Map<String, NodeHealthInfo> nodeHealthInfos = new ConcurrentHashMap<>();

    //故障转移监听器列表
    protected final List<IFailoverListener> failoverListeners = new CopyOnWriteArrayList<>();

    public void initBaseHeartBeatCheckService(String localAddress, HeartBeatCheckSetting heartBeatCheckSetting) {
        this.localAddress = localAddress;
        this.heartBeatCheckSetting = heartBeatCheckSetting;
        this.defaultHeartBeatPath = heartBeatCheckSetting.getDefaultHeartBeatPath();
    }

    @Override
    public void start(String localAddress, HeartBeatCheckSetting heartBeatCheckSetting) {
        if (running.compareAndSet(false, true)) {
            // 初始化
            initBaseHeartBeatCheckService(localAddress, heartBeatCheckSetting);

            LOGGER.info("心跳检测服务启动 - 本地节点: {}", localAddress);
            this.healthCheckExecutorService = createScheduledExecutor();
            this.healthCheckExecutorService.scheduleWithFixedDelay(
                    this::doHealthCheck,
                    0,
                    heartBeatCheckSetting.getCheckInterval(),
                    TimeUnit.MILLISECONDS);
        } else {
            LOGGER.info("心跳检测服务已在运行中- 本地节点: {}", localAddress);
        }
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            try {
                if (healthCheckExecutorService != null) {
                    healthCheckExecutorService.shutdownNow();
                }
                nodeHealthInfos.clear();
                // 清理故障转移监听器
                failoverListeners.clear();
                LOGGER.info("心跳检测服务已停止，清理所有监听器");
            } catch (Exception e) {
                LOGGER.error("停止心跳检测服务异常", e);
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    /**
     * 执行健康检查
     */
    protected void doHealthCheck() {
        try {
            List<String> allBrokers = getAllBrokers();
            List<String> aliveNodes = checkNodesHealth(allBrokers);
            LOGGER.info("健康检查完成 - 总节点数: {}, 存活节点数: {}", allBrokers.size(), aliveNodes.size());
        } catch (Exception e) {
            LOGGER.error("健康检查执行异常", e);
        }
    }

    /**
     * 检查所有节点健康状态
     * @param allBrokers List<String> 示范结果：127.0.0.1:8090、127.0.0.1:8091
     * @return List<String>
     */
    protected List<String> checkNodesHealth(List<String> allBrokers) {
        return allBrokers.stream()
                .filter(broker -> {
                    if (isLocalNode(broker)) {
                        return true; // 本地节点默认存活
                    }
                    return checkNodeHealth(broker);
                })
                .collect(Collectors.toList());
    }

    /**
     * 检查单个节点健康状态
     * @param nodeIp String 示范：127.0.0.1:8090
     * @return boolean
     */
    protected boolean checkNodeHealth(String nodeIp) {
        String nodePath = generateHeartbeatPath(nodeIp);
        try {
            HeartBeatNode node = getHeartBeatNode(nodePath);
            if (node == null) {
                return false;
            }

            // 检查是否停止健康检查
            if (this.heartBeatCheckSetting.getStopHealthCheckSeq() == node.getSeq()) {
                nodeHealthInfos.remove(nodePath);
                return false;
            }

            NodeHealthInfo healthInfo = nodeHealthInfos.computeIfAbsent(nodePath,
                    k -> new NodeHealthInfo(node));

            boolean isHeartBeatUpdated = healthInfo.isHeartBeatUpdated(node);
            if (isHeartBeatUpdated) {
                // 重置计数，说明节点存活
                healthInfo.resetCount();
            } else {
                // 若是心跳不变更，那么则会进行心跳停止计数
                healthInfo.incrementCount();
                LOGGER.info(String.format("find node:%s heartBeat is stop, healthInfo increment count! cur healthInfo: %s", NodeUtil.getNodeAddress(nodePath), healthInfo.getCount()));
            }

            healthInfo.updateNode(node);

            // 检查是否需要故障转移
            if (needFailover(node, healthInfo)) {
                handleNodeFailure(nodePath, node, getDisableHeartBeatNode());
                nodeHealthInfos.remove(nodePath);
                return false;
            }

            return node.getAlive() != null && node.getAlive();
        } catch (Exception e) {
            LOGGER.error("检查节点健康状态失败: {}", nodePath, e);
            return false;
        }
    }

    /**
     * 判断是否需要故障转移
     */
    protected boolean needFailover(HeartBeatNode node, NodeHealthInfo healthInfo) {
        Long seq = node.getSeq();
        Boolean alive = node.getAlive();
        long count = healthInfo.getCount();

        // 节点存活但心跳长时间未更新 【alive=true情况】
        boolean outageCondition = alive != null && alive &&
                seq != null && seq > 0 && count > heartBeatCheckSetting.getOutageThreshold();

        // 节点不存活超过阈值【alive=false情况】
        boolean restartCondition = (alive == null || !alive) && count > heartBeatCheckSetting.getRestartThreshold();

        return outageCondition || restartCondition;
    }

    /**
     * 判断是否为本地节点
     */
    protected boolean isLocalNode(String nodeIp) {
        return localAddress.equals(nodeIp);
    }

    /**
     * 创建调度执行器
     */
    protected ScheduledExecutorService createScheduledExecutor() {
        return ThreadExecutorUtil.createHealthCheckScheduler();
    }

    /**
     * 获取指定所有心跳节点ip
     * 示范结果：127.0.0.1:8090、127.0.0.1:8091
     */
    protected List<String> getAllBrokers() {
        List<String> brokers = this.queryAllBrokers(getHeartBeatPrefix());
        // when query failed, make sure at least itself is alive
        if (brokers.isEmpty()) {
            brokers.add(localAddress);
        }
        return brokers;
    }

    /**
     * 获取指定所有心跳节点ip
     * 示范结果：127.0.0.1:8090、127.0.0.1:8091
     */
    protected abstract List<String> queryAllBrokers(String heartbeatPrefix);

    /**
     * 获取节点心跳数据
     * 示范：ElectorConstant#generateHeartbeatPath，默认路径为：/dagschedulex/brokers/127.0.0.1:8090/heart
     */
    protected abstract HeartBeatNode getHeartBeatNode(String nodePath);


    /**
     * 处理节点故障
     * @param nodePath String 示范：ElectorConstant#generateHeartbeatPath，默认路径为：/dagschedulex/brokers/127.0.0.1:8090/heart
     * @param currentNode HeartBeatNode 当前节点心跳数据
     * @param needSetDisableNode HeartBeatNode 需要设置的不可用的node节点
     */
    protected void handleNodeFailure(String nodePath, HeartBeatNode currentNode, HeartBeatNode needSetDisableNode) {
        LOGGER.warn("处理节点故障 - 路径: {}, 节点: {}", nodePath, extractNodeIp(nodePath));
        String nodeIp = extractNodeIp(nodePath);
        try {
            // 更新最新的心跳（不可用）
            updateDisableHeartBeat(nodePath, currentNode, needSetDisableNode);
            LOGGER.info("已禁用故障节点: {}", nodeIp);

            // 执行故障转移
            executeFailover(nodeIp);
        } catch (Exception e) {
            LOGGER.error("handleNodeFailure 处理节点故障异常: {}， nodeIp：{}", nodePath, nodeIp, e);
        }
    }

    /**
     * 更新最新的心跳（不可用）
     * @param nodePath String
     * @param currentNode HeartBeatNode
     * @param needSetDisableNode HeartBeatNode
     */
    protected abstract void updateDisableHeartBeat(String nodePath, HeartBeatNode currentNode, HeartBeatNode needSetDisableNode);

    /**
     * 获取标记了不可用的node节点
     */
    protected HeartBeatNode getDisableHeartBeatNode() {
        // 标记节点为不可用
        HeartBeatNode disableNode = HeartBeatNode.initNullHeartBeatNode();
        disableNode.setSeq(this.heartBeatCheckSetting.getStopHealthCheckSeq());
        disableNode.setAlive(false);
        return disableNode;
    }

    /**
     * 从路径中提取节点IP
     */
    protected String extractNodeIp(String nodePath) {
        return NodeUtil.getNodeAddress(nodePath);
    }

    /**
     * 序列化心跳节点
     */
    protected String serializeHeartBeatNode(HeartBeatNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            LOGGER.error("序列化心跳节点失败", e);
            return "{}";
        }
    }

    /**
     * 反序列化心跳节点
     */
    protected HeartBeatNode deserializeHeartBeatNode(String data) {
        try {
            return objectMapper.readValue(data, HeartBeatNode.class);
        } catch (Exception e) {
            LOGGER.error("反序列化心跳节点失败: {}", data, e);
            return null;
        }
    }

    /**
     * 添加故障转移监听器
     */
    @Override
    public void addFailoverListener(IFailoverListener listener) {
        if (listener != null && !failoverListeners.contains(listener)) {
            failoverListeners.add(listener);
            LOGGER.info("注册故障转移监听器: {}", listener.getName());
        }
    }

    /**
     * 获取所有故障转移监听器
     */
    public List<IFailoverListener> getFailoverListeners() {
        return new ArrayList<>(failoverListeners);
    }

    /**
     * 节点健康信息内部类
     */
    protected static class NodeHealthInfo {
        private long count;
        private HeartBeatNode lastNode;

        public NodeHealthInfo(HeartBeatNode node) {
            this.count = 0;
            this.lastNode = node;
        }

        public long getCount() {
            return count;
        }

        public void incrementCount() {
            count++;
        }

        public void resetCount() {
            count = 0;
        }

        public boolean isHeartBeatUpdated(HeartBeatNode currentNode) {
            return lastNode != null && currentNode != null &&
                    !currentNode.getSeq().equals(lastNode.getSeq());
        }

        public void updateNode(HeartBeatNode node) {
            this.lastNode = node;
        }
    }

    protected String generateHeartbeatPath(String localAddress) {
        return defaultHeartBeatPath.generateHeartbeatPath(localAddress);
    }

    protected String getHeartBeatPrefix() {
        return defaultHeartBeatPath.getHeartbeatPathPrefix();
    }

    /**
     * 执行故障转移逻辑 - 修改为调用监听器
     */
    protected void executeFailover(String nodeIp) {
        if (failoverListeners.isEmpty()) {
            LOGGER.info("没有注册故障转移监听器，跳过故障转移逻辑 - 节点: {}", nodeIp);
            return;
        }

        LOGGER.info("开始执行故障转移 - 节点: {}, 监听器数量: {}", nodeIp, failoverListeners.size());

        for (IFailoverListener listener : failoverListeners) {
            try {
                LOGGER.info("调用故障转移监听器 {} 处理节点 {}", listener.getName(), nodeIp);
                listener.executeFailover(nodeIp);
            } catch (Exception e) {
                LOGGER.error("故障转移监听器 {} 执行异常 - 节点: {}", listener.getName(), nodeIp, e);
            }
        }

        LOGGER.info("故障转移执行完成 - 节点: {}", nodeIp);
    }

}
