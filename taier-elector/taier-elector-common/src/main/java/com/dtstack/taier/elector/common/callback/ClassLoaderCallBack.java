package com.dtstack.taier.elector.common.callback;

/**
 * ClassLoader回调接口
 * 用于在指定ClassLoader上下文中执行操作
 *
 * @param <M> 返回类型
 * @author dtstack
 */
@FunctionalInterface
public interface ClassLoaderCallBack<M> {

    /**
     * 在指定ClassLoader上下文中执行的操作
     *
     * @return 执行结果
     * @throws Throwable 执行过程中的异常
     */
    M execute() throws Throwable;
}
