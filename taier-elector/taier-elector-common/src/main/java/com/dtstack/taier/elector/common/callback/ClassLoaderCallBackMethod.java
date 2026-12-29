package com.dtstack.taier.elector.common.callback;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ClassLoader回调工具类
 * 用于在指定ClassLoader上下文中执行回调操作，执行完毕后恢复原ClassLoader
 *
 * @author dtstack
 */
public class ClassLoaderCallBackMethod {

    private static final Logger LOG = LoggerFactory.getLogger(ClassLoaderCallBackMethod.class);

    /**
     * 在指定ClassLoader上下文中执行回调
     *
     * @param <M> 返回类型
     * @param callBack 回调对象
     * @param toSetClassLoader 要设置的ClassLoader
     * @param reset 是否在执行后重置ClassLoader
     * @return 回调执行结果
     */
    public static <M> M callbackAndReset(ClassLoaderCallBack<M> callBack, ClassLoader toSetClassLoader, boolean reset) {
        ClassLoader oldClassLoader = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(toSetClassLoader);
            return callBack.execute();
        } catch (Throwable e) {
            LOG.error("Execute callback with custom ClassLoader failed", e);
            throw new RuntimeException("Execute callback failed: " + e.getMessage(), e);
        } finally {
            if (reset) {
                Thread.currentThread().setContextClassLoader(oldClassLoader);
            }
        }
    }

    /**
     * 在指定ClassLoader上下文中执行回调，执行完毕后自动恢复原ClassLoader
     *
     * @param <M> 返回类型
     * @param callBack 回调对象
     * @param toSetClassLoader 要设置的ClassLoader
     * @return 回调执行结果
     */
    public static <M> M callbackAndReset(ClassLoaderCallBack<M> callBack, ClassLoader toSetClassLoader) {
        return callbackAndReset(callBack, toSetClassLoader, true);
    }
}
