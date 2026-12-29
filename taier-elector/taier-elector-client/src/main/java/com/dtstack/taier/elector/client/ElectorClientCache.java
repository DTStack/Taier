package com.dtstack.taier.elector.client;

import com.dtstack.taier.elector.common.cache.client.RealClientCache;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatch;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.exception.ElectorClientException;

/**
 * Elector客户端缓存门面
 * 提供统一的客户端访问入口，对外暴露简洁的API
 *
 * 使用示例:
 * <pre>
 * // 1. 设置插件目录（可选，默认为{user.dir}/electorPlugins/）
 * ElectorClientCache.setPluginDir("/path/to/plugins");
 *
 * // 2. 获取LeaderLatch客户端
 * ILeaderLatch leaderLatch = ElectorClientCache.getLeaderLatch(sourceType, sourceDTO);
 *
 * // 3. 获取HeartBeat客户端
 * IHeartBeatService heartBeatService = ElectorClientCache.getHeartBeatService(sourceType, sourceDTO);
 *
 * // 4. 获取HeartBeatCheck客户端
 * IHeartBeatCheckService heartBeatCheckService = ElectorClientCache.getHeartBeatCheckService(sourceType, sourceDTO);
 * </pre>
 *
 * @author dtstack
 */
public class ElectorClientCache {

    /**
     * 插件根目录
     * 默认为: {user.dir}/electorPlugins/
     */
    private static String pluginDir = String.format("%s/electorPlugins/", System.getProperty("user.dir"));

    /**
     * 设置插件目录路径
     *
     * @param pluginDir 插件目录路径
     */
    public static void setPluginDir(String pluginDir) {
        ElectorClientCache.pluginDir = pluginDir;
        // 同步设置到RealClientCache
        RealClientCache.setPluginDir(pluginDir);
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
     * 获取ILeaderLatch客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param electorConfig elector config配置
     * @return ILeaderLatch实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static ILeaderLatch getLeaderLatch(IElectorSource electorConfig) throws ElectorClientException {
        return RealClientCache.getLeaderLatch(electorConfig.getElectorSourceType(), electorConfig);
    }

    /**
     * 根据插件名称获取ILeaderLatch客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param pluginName 插件名称（如: "mysql", "zookeeper"）
     * @param sourceDTO 数据源配置DTO
     * @return ILeaderLatch实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static ILeaderLatch getLeaderLatch(String pluginName, IElectorSource sourceDTO) throws ElectorClientException {
        return RealClientCache.getLeaderLatch(pluginName, sourceDTO);
    }

    // ==================== IHeartBeatService 相关方法 ====================

    /**
     * 获取IHeartBeatService客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param sourceType 数据源类型（参见DataSourceType）
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatService getHeartBeatService(Integer sourceType, IElectorSource sourceDTO) throws ElectorClientException {
        return RealClientCache.getHeartBeatService(sourceType, sourceDTO);
    }

    /**
     * 根据插件名称获取IHeartBeatService客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param pluginName 插件名称（如: "mysql", "zookeeper"）
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatService getHeartBeatService(String pluginName, IElectorSource sourceDTO) throws ElectorClientException {
        return RealClientCache.getHeartBeatService(pluginName, sourceDTO);
    }

    // ==================== IHeartBeatCheckService 相关方法 ====================

    /**
     * 获取IHeartBeatCheckService客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatCheckService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatCheckService getHeartBeatCheckService(IElectorSource sourceDTO) throws ElectorClientException {
        return RealClientCache.getHeartBeatCheckService(sourceDTO.getElectorSourceType(), sourceDTO);
    }

    /**
     * 根据插件名称获取IHeartBeatCheckService客户端
     * 会自动加载插件并调用init方法初始化
     *
     * @param pluginName 插件名称（如: "mysql", "zookeeper"）
     * @param sourceDTO 数据源配置DTO
     * @return IHeartBeatCheckService实例
     * @throws ElectorClientException 客户端创建或初始化异常
     */
    public static IHeartBeatCheckService getHeartBeatCheckService(String pluginName, IElectorSource sourceDTO) throws ElectorClientException {
        return RealClientCache.getHeartBeatCheckService(pluginName, sourceDTO);
    }

}
