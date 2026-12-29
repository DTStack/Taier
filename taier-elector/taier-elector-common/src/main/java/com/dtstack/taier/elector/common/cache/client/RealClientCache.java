package com.dtstack.taier.elector.common.cache.client;

import com.dtstack.taier.elector.common.cache.client.factory.HeartBeatCheckClientFactory;
import com.dtstack.taier.elector.common.cache.client.factory.HeartBeatClientFactory;
import com.dtstack.taier.elector.common.cache.client.factory.LeaderLatchClientFactory;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatch;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.exception.ElectorClientException;
import com.dtstack.taier.elector.common.source.ElectorSourceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elector客户端缓存管理器
 * 负责管理和缓存ILeaderLatch、IHeartBeatService、IHeartBeatCheckService三种客户端实例
 * 实现类似datasourcex的SPI插件加载机制，并增强支持插件加载后自动init
 *
 * @author dtstack
 */
public class RealClientCache {

    private static final Logger LOG = LoggerFactory.getLogger(RealClientCache.class);

    /**
     * ILeaderLatch 客户端缓存
     * Key: pluginName, Value: ILeaderLatch实例
     */
    private static final Map<String, ILeaderLatch> LEADER_LATCH_CLIENT = new ConcurrentHashMap<>();

    /**
     * IHeartBeatService 客户端缓存
     * Key: pluginName, Value: IHeartBeatService实例
     */
    private static final Map<String, IHeartBeatService> HEARTBEAT_SERVICE_CLIENT = new ConcurrentHashMap<>();

    /**
     * IHeartBeatCheckService 客户端缓存
     * Key: pluginName, Value: IHeartBeatCheckService实例
     */
    private static final Map<String, IHeartBeatCheckService> HEARTBEAT_CHECK_SERVICE_CLIENT = new ConcurrentHashMap<>();

    /**
     * 插件根目录
     * 默认为: {user.dir}/electorPlugins/
     */
    protected static String pluginDir = String.format("%s/electorPlugins/", System.getProperty("user.dir"));

    /**
     * 设置插件目录路径
     *
     * @param pluginDir 插件目录路径
     */
    public static void setPluginDir(String pluginDir) {
        RealClientCache.pluginDir = pluginDir;
        LOG.info("Set plugin directory to: {}", pluginDir);
    }

    /**
     * 获取插件目录路径
     *
     * @return 插件目录路径
     */
    public static String getPluginDir() {
        return pluginDir;
    }

    // ==================== ILeaderLatch 相关方法 ====================

    /**
     * 根据数据源类型获取ILeaderLatch客户端
     *
     * @param sourceType 数据源类型
     * @param sourceDTO 数据源配置DTO
     * @return ILeaderLatch实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static ILeaderLatch getLeaderLatch(Integer sourceType, IElectorSource electorSource) throws ElectorClientException {
        String pluginName = ElectorSourceType.getSourceType(sourceType).getPluginName();
        return getLeaderLatch(pluginName, electorSource);
    }

    /**
     * 根据插件名称获取ILeaderLatch客户端并初始化
     * 与datasourcex不同：加载完插件后会自动调用init方法进行初始化
     *
     * @param pluginName 插件名称
     * @param sourceDTO 数据源配置DTO
     * @return ILeaderLatch实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static ILeaderLatch getLeaderLatch(String pluginName, IElectorSource iElectorSource) throws ElectorClientException {
        try {
            ILeaderLatch leaderLatch = LEADER_LATCH_CLIENT.get(pluginName);
            if (leaderLatch == null) {
                synchronized (LEADER_LATCH_CLIENT) {
                    leaderLatch = LEADER_LATCH_CLIENT.get(pluginName);
                    if (leaderLatch == null) {
                        // 通过工厂创建客户端实例
                        leaderLatch = LeaderLatchClientFactory. createPluginClass(pluginName);
                        // 自动调用init初始化
                        Properties properties = iElectorSource.toProperties();
                        leaderLatch.init(properties);
                        LEADER_LATCH_CLIENT.put(pluginName, leaderLatch);
                        LOG.info("Created and initialized ILeaderLatch for plugin: {}", pluginName);
                    }
                }
            }
            return leaderLatch;
        } catch (Throwable e) {
            LOG.error("Failed to get or initialize ILeaderLatch for plugin: {}", pluginName, e);
            throw new ElectorClientException("Failed to get ILeaderLatch: " + e.getMessage(), e);
        }
    }

    // ==================== IHeartBeatService 相关方法 ====================

    /**
     * 根据数据源类型获取IHeartBeatService客户端
     *
     * @param sourceType 数据源类型
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatService getHeartBeatService(Integer sourceType, IElectorSource sourceDTO) throws ElectorClientException {
        String pluginName = ElectorSourceType.getSourceType(sourceType).getPluginName();
        return getHeartBeatService(pluginName, sourceDTO);
    }

    /**
     * 根据插件名称获取IHeartBeatService客户端并初始化
     * 与datasourcex不同：加载完插件后会自动调用init方法进行初始化
     *
     * @param pluginName 插件名称
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatService getHeartBeatService(String pluginName, IElectorSource sourceDTO) throws ElectorClientException {
        try {
            IHeartBeatService heartBeatService = HEARTBEAT_SERVICE_CLIENT.get(pluginName);
            if (heartBeatService == null) {
                synchronized (HEARTBEAT_SERVICE_CLIENT) {
                    heartBeatService = HEARTBEAT_SERVICE_CLIENT.get(pluginName);
                    if (heartBeatService == null) {
                        // 通过工厂创建客户端实例
                        heartBeatService = HeartBeatClientFactory.createPluginClass(pluginName);
                        // 自动调用init初始化（增强功能）
                        Properties properties = sourceDTO != null ? sourceDTO.toProperties() : new Properties();
                        heartBeatService.init(properties);
                        HEARTBEAT_SERVICE_CLIENT.put(pluginName, heartBeatService);
                        LOG.info("Created and initialized IHeartBeatService for plugin: {}", pluginName);
                    }
                }
            }
            return heartBeatService;
        } catch (Throwable e) {
            LOG.error("Failed to get or initialize IHeartBeatService for plugin: {}", pluginName, e);
            throw new ElectorClientException("Failed to get IHeartBeatService: " + e.getMessage(), e);
        }
    }

    // ==================== IHeartBeatCheckService 相关方法 ====================

    /**
     * 根据数据源类型获取IHeartBeatCheckService客户端
     *
     * @param sourceType 数据源类型
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatCheckService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatCheckService getHeartBeatCheckService(Integer sourceType, IElectorSource sourceDTO) throws ElectorClientException {
        String pluginName = ElectorSourceType.getSourceType(sourceType).getPluginName();
        return getHeartBeatCheckService(pluginName, sourceDTO);
    }

    /**
     * 根据插件名称获取IHeartBeatCheckService客户端并初始化
     * 与datasourcex不同：加载完插件后会自动调用init方法进行初始化
     *
     * @param pluginName 插件名称
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatCheckService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatCheckService getHeartBeatCheckService(String pluginName, IElectorSource sourceDTO) throws ElectorClientException {
        try {
            IHeartBeatCheckService heartBeatCheckService = HEARTBEAT_CHECK_SERVICE_CLIENT.get(pluginName);
            if (heartBeatCheckService == null) {
                synchronized (HEARTBEAT_CHECK_SERVICE_CLIENT) {
                    heartBeatCheckService = HEARTBEAT_CHECK_SERVICE_CLIENT.get(pluginName);
                    if (heartBeatCheckService == null) {
                        // 通过工厂创建客户端实例
                        heartBeatCheckService = HeartBeatCheckClientFactory.createPluginClass(pluginName);
                        // 自动调用init初始化（增强功能）
                        Properties properties = sourceDTO != null ? sourceDTO.toProperties() : new Properties();
                        heartBeatCheckService.init(properties);
                        HEARTBEAT_CHECK_SERVICE_CLIENT.put(pluginName, heartBeatCheckService);
                        LOG.info("Created and initialized IHeartBeatCheckService for plugin: {}", pluginName);
                    }
                }
            }
            return heartBeatCheckService;
        } catch (Throwable e) {
            LOG.error("Failed to get or initialize IHeartBeatCheckService for plugin: {}", pluginName, e);
            throw new ElectorClientException("Failed to get IHeartBeatCheckService: " + e.getMessage(), e);
        }
    }

}
