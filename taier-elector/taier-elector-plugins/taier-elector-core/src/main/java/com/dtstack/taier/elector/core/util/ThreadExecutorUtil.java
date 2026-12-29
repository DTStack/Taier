package com.dtstack.taier.elector.core.util;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

public class ThreadExecutorUtil {

    private static final Logger log = LoggerFactory.getLogger(ThreadExecutorUtil.class);

    /**
     * 创建主节点刷新任务调度器
     */
    public static ScheduledExecutorService createHealthCheckScheduler() {
        return createNamedScheduledExecutor("HeartBeat-Check");
    }

    /**
     * 创建主节点刷新任务调度器
     */
    public static ScheduledExecutorService createRefreshTaskScheduler() {
        return createNamedScheduledExecutor("LeaderLatch-Refresh");
    }

    /**
     * 创建从节点检查任务调度器
     */
    public static ScheduledExecutorService createCheckScheduler() {
        return createNamedScheduledExecutor("LeaderLatch-Check");
    }

    /**
     * 创建命名调度器（非守护线程，带异常处理）
     */
    private static ScheduledExecutorService createNamedScheduledExecutor(String namePrefix) {
        ThreadFactory threadFactory = new ThreadFactory() {
            private final AtomicInteger threadNumber = new AtomicInteger(1);

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r);
                t.setName(namePrefix + "-" + threadNumber.getAndIncrement());
                t.setDaemon(false);

                // 设置未捕获异常处理器，防止任务异常导致线程静默死亡
                t.setUncaughtExceptionHandler((thread, throwable) -> {
                    log.error("Uncaught exception in thread: {}", thread.getName(), throwable);
                });

                return t;
            }
        };

        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, threadFactory);

        // 设置线程池的拒绝策略
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());

        return executor;
    }

}
