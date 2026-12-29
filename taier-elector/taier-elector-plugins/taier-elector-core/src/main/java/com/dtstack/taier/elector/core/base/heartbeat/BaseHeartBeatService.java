package com.dtstack.taier.elector.core.base.heartbeat;

import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.core.base.heartbeat.domain.HeartBeatNode;
import com.dtstack.taier.elector.core.exception.HeartBeatException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 心跳服务抽象基类
 */
public abstract class BaseHeartBeatService implements IHeartBeatService {

    protected static final Logger LOGGER = LoggerFactory.getLogger(BaseHeartBeatService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    protected static final int DEFAULT_CHECK_INTERVAL = 1000;

    protected final AtomicBoolean running = new AtomicBoolean(false);
    protected ScheduledExecutorService scheduledService;
    protected final int checkInterval = DEFAULT_CHECK_INTERVAL;

    // 自定义心跳路径实体
    private DefaultHeartBeatPath defaultHeartBeatPath = new DefaultHeartBeatPath();

    protected String localAddress;
    protected String heartbeatPath;

    protected void initBaseHeartBeatService(String localAddress, DefaultHeartBeatPath defaultHeartBeatPath) {
        this.localAddress = localAddress;
        this.defaultHeartBeatPath = defaultHeartBeatPath;
        // 心跳路径初始化
        this.heartbeatPath = generateHeartbeatPath(localAddress);
        this.scheduledService = new ScheduledThreadPoolExecutor(1,
                r -> {
                    Thread thread = new Thread(r, "HeartBeat-Thread");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    @Override
    public void startSendHeartBeat(String nodeIp, DefaultHeartBeatPath defaultHeartBeatPath) {
        if (!running.compareAndSet(false, true)) {
            LOGGER.info("localAddress: {}, 心跳服务已经在运行中", localAddress);
            return;
        }

        try {
            this.initBaseHeartBeatService(nodeIp, defaultHeartBeatPath);

            // 初始化心跳记录
            initHeartBeat();

            // 启动定时任务
            scheduledService.scheduleWithFixedDelay(
                    this::doHeartBeat,
                    0,
                    checkInterval,
                    TimeUnit.MILLISECONDS);

            // 注册关闭钩子
            Runtime.getRuntime().addShutdownHook(new Thread(this::stop));

            LOGGER.info("心跳服务已启动 - 节点: {}, 间隔: {}ms", localAddress, checkInterval);
        } catch (Exception e) {
            running.set(false);
            LOGGER.error("启动心跳服务失败", e);
            throw new RuntimeException("启动心跳服务失败", e);
        }
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            try {
                scheduledService.shutdownNow();
                LOGGER.info("心跳服务已停止 - 节点: {}", localAddress);
            } catch (Exception e) {
                LOGGER.error("停止心跳服务异常", e);
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public String getLocalAddress() {
        return localAddress;
    }

    /**
     * 完成发送心跳主逻辑
     */
    protected void doHeartBeat() {
        // 1、读取当前的心跳
        HeartBeatNode oldNode = readCurHeartBeat(this.heartbeatPath);

        // 2、创建新心跳节点并更新最新的心跳
        HeartBeatNode newNode = HeartBeatNode.initHeartBeatNode();

        if (oldNode != null && oldNode.getSeq() != null) {
            newNode.setSeq(oldNode.getSeq() + 1);
        }

        // 3、更新心跳记录
        updateLatestHeartBeat(this.heartbeatPath, newNode);
    }

    /**
     * 更新最新心跳
     * @param newNode HeartBeatNode
     * @return void
     */
    protected void updateLatestHeartBeat(String heartbeatPath, HeartBeatNode newNode) {
        throw new HeartBeatException("not support updateLatestHeartBeat");
    }

    /**
     * 读取当前的心跳
     * @param heartbeatPath String
     * @return HeartBeatNode
     */
    protected HeartBeatNode readCurHeartBeat(String heartbeatPath) {
        throw new HeartBeatException("not support updateLatestHeartBeat");
    }

    /**
     * 初始化心跳记录
     */
    protected abstract void initHeartBeat();

    /**
     * 获取到所有存活的节点
     */
    public List<String> getAllAliveBrokers() {
        List<String> alives = this.queryAllAliveBrokers(getHeartBeatPrefix());
        // when query failed, make sure at least itself is alive
        if (alives.isEmpty()) {
            alives.add(localAddress);
        }
        return alives;
    }

    /**
     * 获取到所有心跳节点
     * 示范结果：127.0.0.1:8090、127.0.0.1:8091
     */
    public List<String> queryAllAliveBrokers(String heartbeatPrefix) {
        throw new HeartBeatException("not support queryAllAliveNodes");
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

    protected String generateHeartbeatPath(String localAddress) {
        return defaultHeartBeatPath.generateHeartbeatPath(localAddress);
    }

    protected String getHeartBeatPrefix() {
        return defaultHeartBeatPath.getHeartbeatPathPrefix();
    }
}
