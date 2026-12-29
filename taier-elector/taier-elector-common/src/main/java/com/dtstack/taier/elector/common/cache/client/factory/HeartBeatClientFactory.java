package com.dtstack.taier.elector.common.cache.client.factory;

import com.dtstack.taier.elector.common.cache.client.ClassLoaderCache;
import com.dtstack.taier.elector.common.callback.ClassLoaderCallBack;
import com.dtstack.taier.elector.common.callback.ClassLoaderCallBackMethod;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.exception.ElectorLoaderException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;
import java.util.ServiceLoader;

/**
 * IHeartBeatService客户端工厂
 * 负责通过SPI机制加载并创建IHeartBeatService实例
 *
 * @author dtstack
 */
public class HeartBeatClientFactory {

    private static final Logger LOG = LoggerFactory.getLogger(HeartBeatClientFactory.class);

    /**
     * 创建IHeartBeatService插件实例
     * 使用SPI机制从指定插件中加载实现类
     *
     * @param pluginName 插件名称
     * @return IHeartBeatService实例
     * @throws Exception 插件加载异常
     */
    public static IHeartBeatService createPluginClass(String pluginName) throws Exception {
        LOG.info("Loading IHeartBeatService plugin: {}", pluginName);

        // 1. 获取插件对应的ClassLoader
        ClassLoader classLoader = ClassLoaderCache.getClassLoader(pluginName);

        // 2. 在指定ClassLoader上下文中加载插件实现
        return ClassLoaderCallBackMethod.callbackAndReset((ClassLoaderCallBack<IHeartBeatService>) () -> {
            // 3. 使用Java SPI机制加载服务实现
            ServiceLoader<IHeartBeatService> serviceLoader = ServiceLoader.load(IHeartBeatService.class);
            Iterator<IHeartBeatService> iterator = serviceLoader.iterator();

            if (!iterator.hasNext()) {
                throw new ElectorLoaderException(
                        "No IHeartBeatService implementation found for plugin: " + pluginName);
            }

            // 4. 获取第一个实现类（通常每个插件只有一个实现）
            IHeartBeatService heartBeatService = iterator.next();
            LOG.info("Loaded IHeartBeatService implementation: {} for plugin: {}",
                    heartBeatService.getClass().getName(), pluginName);

            // 5. 检查是否有多个实现（警告但不报错）
            if (iterator.hasNext()) {
                LOG.warn("Multiple IHeartBeatService implementations found for plugin: {}, using the first one: {}",
                        pluginName, heartBeatService.getClass().getName());
            }

            return heartBeatService;
        }, classLoader);
    }
}
