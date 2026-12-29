package com.dtstack.taier.elector.common.classloader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Elector自定义ClassLoader
 * 用于实现插件隔离，支持自定义类加载逻辑
 *
 * @author dtstack
 */
public class ElectorClassLoader extends URLClassLoader {

    private static final Logger LOG = LoggerFactory.getLogger(ElectorClassLoader.class);

    /**
     * 需要由父ClassLoader加载的包前缀
     * 这些类使用父类加载器加载，避免版本冲突
     */
    private static final String[] PARENT_FIRST_PATTERNS = {
            "com.dtstack.taier.elector.common.",
            "com.dtstack.taier.elector.client.",
            "org.slf4j.",
            "org.apache.commons."
    };

    /**
     * 需要由当前ClassLoader加载的包前缀
     * 这些类强制使用当前类加载器，优先级高于父类加载器
     */
    private static final String[] CHILD_FIRST_PATTERNS = {
            // 可以添加需要插件隔离的包
    };

    public ElectorClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            // 1. 检查是否已加载
            Class<?> loadedClass = findLoadedClass(name);
            if (loadedClass != null) {
                return loadedClass;
            }

            // 2. 子类优先加载模式：对于指定的包，优先从子类加载器加载
            for (String pattern : CHILD_FIRST_PATTERNS) {
                if (name.startsWith(pattern)) {
                    return loadClassChildFirst(name, resolve);
                }
            }

            // 3. 父类优先加载模式（默认）：对于指定的包，优先从父类加载器加载
            for (String pattern : PARENT_FIRST_PATTERNS) {
                if (name.startsWith(pattern)) {
                    return loadClassParentFirst(name, resolve);
                }
            }

            // 4. 其他类使用双亲委派模型
            return super.loadClass(name, resolve);
        }
    }

    /**
     * 子类优先加载：优先从当前类加载器加载
     */
    private Class<?> loadClassChildFirst(String name, boolean resolve) throws ClassNotFoundException {
        try {
            Class<?> clazz = findClass(name);
            if (resolve) {
                resolveClass(clazz);
            }
            LOG.debug("Load class {} with child-first classloader", name);
            return clazz;
        } catch (ClassNotFoundException e) {
            // 当前类加载器找不到，委托给父类加载器
            return super.loadClass(name, resolve);
        }
    }

    /**
     * 父类优先加载：优先从父类加载器加载
     */
    private Class<?> loadClassParentFirst(String name, boolean resolve) throws ClassNotFoundException {
        try {
            return super.loadClass(name, resolve);
        } catch (ClassNotFoundException e) {
            // 父类加载器找不到，尝试从当前类加载器加载
            Class<?> clazz = findClass(name);
            if (resolve) {
                resolveClass(clazz);
            }
            LOG.debug("Load class {} with parent-first classloader (fallback to child)", name);
            return clazz;
        }
    }

    @Override
    public void addURL(URL url) {
        super.addURL(url);
    }
}
