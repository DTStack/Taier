package com.dtstack.taier.elector.common.cache.client;

import com.dtstack.taier.elector.common.classloader.ElectorClassLoader;
import com.dtstack.taier.elector.common.exception.ElectorLoaderException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ClassLoader缓存管理器
 * 负责为每个插件创建独立的ClassLoader，并缓存管理
 *
 * @author dtstack
 */
public class ClassLoaderCache {

    private static final Logger LOG = LoggerFactory.getLogger(ClassLoaderCache.class);

    /**
     * 插件名称 - ClassLoader 缓存映射
     */
    private static final Map<String, ClassLoader> PLUGIN_CLASSLOADER = new ConcurrentHashMap<>();

    /**
     * 获取指定插件的ClassLoader
     * 使用双检锁实现线程安全的懒加载
     *
     * @param pluginName 插件名称
     * @return 对应的ClassLoader
     * @throws Exception 插件加载异常
     */
    public static ClassLoader getClassLoader(String pluginName) throws Exception {
        ClassLoader classLoader = PLUGIN_CLASSLOADER.get(pluginName);
        if (null != classLoader) {
            return classLoader;
        }

        synchronized (ClassLoaderCache.class) {
            classLoader = PLUGIN_CLASSLOADER.get(pluginName);
            if (classLoader == null) {
                classLoader = getClassLoader(pluginName, getFileByPluginName(pluginName));
                PLUGIN_CLASSLOADER.put(pluginName, classLoader);
                LOG.info("Created ClassLoader for plugin: {}", pluginName);
            }
        }

        return classLoader;
    }

    /**
     * 根据插件目录创建ClassLoader
     *
     * @param pluginName 插件名称（用于日志）
     * @param pluginDir 插件目录
     * @return 创建的ClassLoader
     * @throws MalformedURLException URL格式异常
     */
    private static ClassLoader getClassLoader(String pluginName, File pluginDir) throws MalformedURLException {
        File[] files = pluginDir.listFiles();
        List<URL> urlList = new ArrayList<>();

        if (files == null || files.length == 0) {
            throw new ElectorLoaderException(
                    String.format("Plugin directory is empty or not accessible: %s", pluginDir.getAbsolutePath()));
        }

        // 扫描插件目录下所有jar文件
        for (File file : files) {
            if (file.isFile() && file.getName().endsWith(".jar")) {
                LOG.info("Loading plugin jar - plugin: {}, jar: {}", pluginName, file.getName());
                urlList.add(file.toURI().toURL());
            }
        }

        if (urlList.isEmpty()) {
            throw new ElectorLoaderException(
                    String.format("No jar files found in plugin directory: %s", pluginDir.getAbsolutePath()));
        }

        // 创建自定义ClassLoader，使用当前线程的ClassLoader作为父加载器
        return new ElectorClassLoader(
                urlList.toArray(new URL[0]),
                Thread.currentThread().getContextClassLoader());
    }

    /**
     * 根据插件名称获取插件目录
     *
     * @param pluginName 插件名称
     * @return 插件目录文件
     * @throws Exception 目录不存在异常
     */
    private static File getFileByPluginName(String pluginName) throws Exception {
        String pluginPath = String.format("%s/%s",
                RealClientCache.getPluginDir(), pluginName).replaceAll("//*", "/");
        File pluginDir = new File(pluginPath);

        if (!pluginDir.exists() || !pluginDir.isDirectory()) {
            throw new Exception(String.format("Plugin directory not found: %s", pluginPath));
        }

        return pluginDir;
    }

    /**
     * 清除指定插件的ClassLoader缓存
     * 用于插件卸载或重新加载场景
     *
     * @param pluginName 插件名称
     */
    public static void removeClassLoader(String pluginName) {
        ClassLoader removed = PLUGIN_CLASSLOADER.remove(pluginName);
        if (removed != null) {
            LOG.info("Removed ClassLoader for plugin: {}", pluginName);
        }
    }

    /**
     * 清除所有ClassLoader缓存
     * 用于测试或系统重置场景
     */
    public static void clearAll() {
        PLUGIN_CLASSLOADER.clear();
        LOG.info("Cleared all ClassLoader cache");
    }

    /**
     * 获取缓存的ClassLoader数量
     *
     * @return 缓存数量
     */
    public static int getCachedSize() {
        return PLUGIN_CLASSLOADER.size();
    }
}
