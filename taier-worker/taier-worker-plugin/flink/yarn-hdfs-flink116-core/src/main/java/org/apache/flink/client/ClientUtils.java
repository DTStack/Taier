/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.flink.client;

import com.dtstack.taier.flink.classloader.ChildFirstClassLoader;
import com.dtstack.taier.flink.constant.ConfigConstant;
import org.apache.flink.api.common.JobExecutionResult;
import org.apache.flink.api.common.JobStatus;
import org.apache.flink.client.program.ClusterClient;
import org.apache.flink.client.program.ContextEnvironment;
import org.apache.flink.client.program.PackagedProgram;
import org.apache.flink.client.program.ProgramInvocationException;
import org.apache.flink.client.program.StreamContextEnvironment;
import org.apache.flink.client.program.rest.retry.ExponentialWaitStrategy;
import org.apache.flink.client.program.rest.retry.WaitStrategy;
import org.apache.flink.configuration.Configuration;
import org.apache.flink.configuration.CoreOptions;
import org.apache.flink.configuration.DeploymentOptions;
import org.apache.flink.core.execution.DetachedJobExecutionResult;
import org.apache.flink.core.execution.PipelineExecutorServiceLoader;
import org.apache.flink.runtime.client.JobInitializationException;
import org.apache.flink.runtime.jobgraph.JobGraph;
import org.apache.flink.runtime.jobmaster.JobResult;
import org.apache.flink.util.ExceptionUtils;
import org.apache.flink.util.FlinkUserCodeClassLoader;
import org.apache.flink.util.FlinkUserCodeClassLoaders;
import org.apache.flink.util.SerializedThrowable;
import org.apache.flink.util.function.SupplierWithException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileInputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.apache.flink.util.Preconditions.checkNotNull;

/**
 * Utility functions for Flink client.
 *
 * <p>基线：Flink 1.16.2 官方实现（{@code executeProgram}、{@code waitUntilJobInitializationFinished}、
 * 4 参 {@code buildUserCodeClassLoader} 均为官方原样）。
 *
 * <p>Taier 扩展两点：
 *
 * <ul>
 *   <li>{@code submitJob(ClusterClient, JobGraph, timeout, unit)}：官方 1.16 已移除该方法，
 *       Taier 提交作业依赖它，按 1.12 语义（detached 提交 + 超时）补回
 *   <li>5 参 {@code buildUserCodeClassLoader(..., cache)}：按 jar MD5 复用 {@link URLClassLoader}，
 *       避免同一批 jar 反复解压与建加载器
 * </ul>
 *
 * <p><b>注意：</b>缓存中的 {@link URLClassLoader} 是跨 {@code PackagedProgram} 共享的进程级实例，
 * 一旦启用缓存，任何持有者都<b>不能</b>调用其 {@code close()}，否则后续命中缓存的提交会报
 * {@code zip file closed}。这也正是 112 版 {@code PackagedProgram} 删掉 {@code close()}、
 * 只保留 {@code deleteExtractedLibraries()} 的原因。
 */
public enum ClientUtils {
    ;

    private static final Logger LOG = LoggerFactory.getLogger(ClientUtils.class);

    /** 进程级类加载器缓存，key = resolveOrder + 各 jar 的 MD5 */
    private static final Map<String, URLClassLoader> CACHE_CLASS_LOADER = new ConcurrentHashMap<>();

    // ---------------------------------------------------------------------
    // 官方 1.16.2 原样保留（Flink 内部与 PackagedProgram 依赖其签名，不可删改）
    // ---------------------------------------------------------------------

    public static URLClassLoader buildUserCodeClassLoader(
            List<URL> jars, List<URL> classpaths, ClassLoader parent, Configuration configuration) {
        final URL[] urls = toUrls(jars, classpaths);
        return createUserCodeClassLoader(urls, parent, configuration);
    }

    /**
     * 按 {@code classloader.resolve-order} 构建用户代码加载器。
     *
     * <p>child-first 时改用插件自己的 {@link ChildFirstClassLoader}：Flink 1.16 的原生实现
     * 只支持「prefix 命中就 parent-first」，无法为个别类开例外，而 chunjun 发行包替换的
     * {@code StreamGraph} 等类可按名单从用户包加载。</p>
     *
     * <p>判定用 {@code startsWith} 而不是全等：线上 session 配置写的是
     * {@code child-first-cache}（带缓存标记的 child-first），Flink 原生只认
     * {@code child-first} / {@code parent-first}，全等判断会把它漏到原版分支里，
     * 由 {@code ResolveOrder.fromString} 抛 {@code IllegalArgumentException}。</p>
     */
    private static URLClassLoader createUserCodeClassLoader(
            URL[] urls, ClassLoader parent, Configuration configuration) {
        String resolveOrder = configuration.getString(CoreOptions.CLASSLOADER_RESOLVE_ORDER);
        if (resolveOrder != null && resolveOrder.trim().toLowerCase().startsWith("child-first")) {
            return new ChildFirstClassLoader(
                    urls,
                    parent,
                    CoreOptions.getParentFirstLoaderPatterns(configuration),
                    parseChildFirstLoaderPatterns(configuration),
                    FlinkUserCodeClassLoader.NOOP_EXCEPTION_HANDLER);
        }
        return FlinkUserCodeClassLoaders.create(urls, parent, configuration);
    }

    /** 解析 child-first 名单；未配置时用插件默认值 */
    private static List<String> parseChildFirstLoaderPatterns(Configuration configuration) {
        String patterns = configuration.getString(
                ConfigConstant.CHILD_FIRST_LOADER_PATTERNS,
                ConfigConstant.CHILD_FIRST_LOADER_PATTERNS_DEFAULT);
        List<String> result = new ArrayList<>();
        if (patterns != null) {
            for (String pattern : patterns.split(";")) {
                if (!pattern.trim().isEmpty()) {
                    result.add(pattern.trim());
                }
            }
        }
        return result;
    }

    public static void executeProgram(
            PipelineExecutorServiceLoader executorServiceLoader,
            Configuration configuration,
            PackagedProgram program,
            boolean enforceSingleJobExecution,
            boolean suppressSysout)
            throws ProgramInvocationException {
        checkNotNull(executorServiceLoader);
        final ClassLoader userCodeClassLoader = program.getUserCodeClassLoader();
        final ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(userCodeClassLoader);

            LOG.info(
                    "Starting program (detached: {})",
                    !configuration.getBoolean(DeploymentOptions.ATTACHED));

            ContextEnvironment.setAsContext(
                    executorServiceLoader,
                    configuration,
                    userCodeClassLoader,
                    enforceSingleJobExecution,
                    suppressSysout);

            StreamContextEnvironment.setAsContext(
                    executorServiceLoader,
                    configuration,
                    userCodeClassLoader,
                    enforceSingleJobExecution,
                    suppressSysout);

            try {
                program.invokeInteractiveModeForExecution();
            } finally {
                ContextEnvironment.unsetAsContext();
                StreamContextEnvironment.unsetAsContext();
            }
        } finally {
            Thread.currentThread().setContextClassLoader(contextClassLoader);
        }
    }

    /**
     * This method blocks until the job status is not INITIALIZING anymore.
     *
     * @param jobStatusSupplier supplier returning the job status.
     * @param jobResultSupplier supplier returning the job result. This will only be called if the
     *     job reaches the FAILED state.
     * @throws JobInitializationException If the initialization failed
     */
    public static void waitUntilJobInitializationFinished(
            SupplierWithException<JobStatus, Exception> jobStatusSupplier,
            SupplierWithException<JobResult, Exception> jobResultSupplier,
            ClassLoader userCodeClassloader)
            throws JobInitializationException {
        LOG.debug("Wait until job initialization is finished");
        WaitStrategy waitStrategy = new ExponentialWaitStrategy(50, 2000);
        try {
            JobStatus status = jobStatusSupplier.get();
            long attempt = 0;
            while (status == JobStatus.INITIALIZING) {
                Thread.sleep(waitStrategy.sleepTime(attempt++));
                status = jobStatusSupplier.get();
            }
            if (status == JobStatus.FAILED) {
                JobResult result = jobResultSupplier.get();
                Optional<SerializedThrowable> throwable = result.getSerializedThrowable();
                if (throwable.isPresent()) {
                    Throwable t = throwable.get().deserializeError(userCodeClassloader);
                    if (t instanceof JobInitializationException) {
                        throw t;
                    }
                }
            }
        } catch (JobInitializationException initializationException) {
            throw initializationException;
        } catch (Throwable throwable) {
            ExceptionUtils.checkInterrupted(throwable);
            throw new RuntimeException("Error while waiting for job to be initialized", throwable);
        }
    }

    // ---------------------------------------------------------------------
    // Taier 扩展
    // ---------------------------------------------------------------------

    /**
     * 带缓存的类加载器构建。
     *
     * @param cache true 时按 jar MD5 复用已有加载器；false 等价于官方 4 参版本
     */
    public static URLClassLoader buildUserCodeClassLoader(
            List<URL> jars,
            List<URL> classpaths,
            ClassLoader parent,
            Configuration configuration,
            boolean cache) {
        final URL[] urls = toUrls(jars, classpaths);
        if (!cache) {
            return createUserCodeClassLoader(urls, parent, configuration);
        }

        // 用副本排序算 key，避免 jar 顺序不同导致缓存击穿，同时不改变实际加载顺序
        final URL[] sorted = urls.clone();
        Arrays.sort(sorted, Comparator.comparing(URL::toString));
        final StringBuilder keyBuilder = new StringBuilder();
        keyBuilder.append(configuration.getString(CoreOptions.CLASSLOADER_RESOLVE_ORDER));
        for (URL url : sorted) {
            keyBuilder.append('_').append(md5(url));
        }
        final String cacheKey = keyBuilder.toString();

        return CACHE_CLASS_LOADER.computeIfAbsent(
                cacheKey, key -> createUserCodeClassLoader(urls, parent, configuration));
    }

    /**
     * 提交作业并等待提交完成。官方 1.16 已删除该方法，此处按 1.12 语义补回：
     * 结果用 {@link DetachedJobExecutionResult} 包装，只代表「提交成功」，不代表作业执行结束。
     *
     * @param timeout 等待提交结果的超时时间
     */
    public static JobExecutionResult submitJob(
            ClusterClient<?> client, JobGraph jobGraph, long timeout, TimeUnit unit)
            throws ProgramInvocationException, TimeoutException {
        checkNotNull(client);
        checkNotNull(jobGraph);
        try {
            return client.submitJob(jobGraph)
                    .thenApply(DetachedJobExecutionResult::new)
                    .get(timeout, unit);
        } catch (InterruptedException | ExecutionException e) {
            ExceptionUtils.checkInterrupted(e);
            throw new ProgramInvocationException(
                    "Could not run job in detached mode.", jobGraph.getJobID(), e);
        }
    }

    private static URL[] toUrls(List<URL> jars, List<URL> classpaths) {
        final URL[] urls = new URL[jars.size() + classpaths.size()];
        for (int i = 0; i < jars.size(); i++) {
            urls[i] = jars.get(i);
        }
        for (int i = 0; i < classpaths.size(); i++) {
            urls[i + jars.size()] = classpaths.get(i);
        }
        return urls;
    }

    private static String md5(URL url) {
        try (FileInputStream inputStream = new FileInputStream(url.getPath())) {
            final MessageDigest digest = MessageDigest.getInstance("MD5");
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            final byte[] hash = digest.digest();
            final StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute md5 for " + url, e);
        }
    }
}
