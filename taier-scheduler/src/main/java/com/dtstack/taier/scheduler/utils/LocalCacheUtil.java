/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dtstack.taier.scheduler.utils;

import com.dtstack.taier.common.constant.CommonConstant;
import com.dtstack.taier.scheduler.cache.component.ZkCacheClient;
import com.dtstack.taier.scheduler.zookeeper.watcher.LocalCacheWatcher;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalCause;
import com.google.common.cache.RemovalListeners;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 本地缓存
 *
 * @author qiuyun
 * @version 1.0
 * @date 2022-01-18 20:40
 */
@Component
@ConditionalOnProperty(name = "taier.cache.backend", havingValue = "zookeeper", matchIfMissing = true)
public class LocalCacheUtil {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalCacheUtil.class);

    /**
     * {group:Cache}
     */
    private static Map<String, Cache> cacheMap = new ConcurrentHashMap<>();

    @Autowired
    private ZkCacheClient zkCacheClient;

    private static final String NULL_STRING = "null";

    /**
     * 一天
     * */
    public static long ONE_DAY_IN_MS = 24 * 3600 * 1000L;

    /**
     * 一周
     */
    public static long ONE_WEEK_IN_MS = 7 * ONE_DAY_IN_MS;

    /**
     * 用 ":" 拼接参数
     * @param params
     * @return
     */
    public static String generateKey(Object... params) {
        if (ObjectUtils.isEmpty(params)) {
            return NULL_STRING;
        }
        return StringUtils.arrayToDelimitedString(params, CommonConstant.SYMBOL_COLON);
    }

    /**
     * 获取缓存内容
     *
     * @param group 分组
     * @param key   key
     * @return 缓存对象
     */
    public Object get(String group, String key) {
        PathUtil.check(group, "group");
        PathUtil.check(key, "key");
        Cache cache = cacheMap.get(group);
        if (cache == null) {
            return null;
        }
        return cache.getIfPresent(key);
    }

    /**
     * 写缓存
     *
     * @param group  分组
     * @param key    key
     * @param val    值
     * @param expireInMillisecond 过期时间
     */
    public void put(String group, String key, Object val, Long expireInMillisecond) {
        PathUtil.check(group, "group");
        PathUtil.check(key, "key");
        Cache cache = getCache(group, expireInMillisecond);
        cache.put(key, val);
        zkCacheClient.setWatcher(group, key, new LocalCacheWatcher(this));
    }

    /**
     * 删除缓存，并实现多节点最终一致性
     *
     * @param group 分组
     * @param key   key
     */
    public void remove(String group, String key) {
        PathUtil.check(group, "group");
        PathUtil.check(key, "key");
        Cache cache = cacheMap.get(group);
        if (cache != null) {
            cache.invalidate(key);
        }
        zkCacheClient.delete(group, key);
    }

    /**
     * 删除缓存，并实现多节点最终一致性
     *
     * @param group 分组
     */
    public void removeGroup(String group) {
        PathUtil.check(group, "group");
        Cache cache = cacheMap.get(group);
        if (cache != null) {
            cache.invalidateAll();
        }
        zkCacheClient.deleteGroup(group);
    }

    /**
     * 仅删除本地缓存
     *
     * @param group
     * @param key
     */
    public void removeLocal(String group, String key) {
        PathUtil.check(group, "group");
        PathUtil.check(key, "key");
        Cache cache = cacheMap.get(group);
        if (cache != null) {
            cache.invalidate(key);
        }
    }

    /**
     * 仅删除本地全部缓存
     */
    public void removeLocalAll() {
        for (String group : cacheMap.keySet()) {
            Cache cache = cacheMap.get(group);
            if (cache != null) {
                cache.invalidateAll();
            }
        }
    }

    /**
     * 获取cache
     *
     * @param group               分组
     * @param expireInMillisecond 超时时间
     * @return cache
     */
    private Cache getCache(String group, Long expireInMillisecond) {
        return cacheMap.computeIfAbsent(group, k -> CacheBuilder.newBuilder()
                .maximumSize(2000)
                .expireAfterWrite(expireInMillisecond, TimeUnit.MILLISECONDS)
                // 注册缓存数据被移除后的异步监听器
                .removalListener(RemovalListeners.asynchronous((notification) -> {
                    RemovalCause cause = notification.getCause();
                    if (cause == RemovalCause.EXPIRED) {
                        // 缓存过期则删除 zk 节点
                        LOGGER.info("key={},value={},reason={}", notification.getKey(), notification.getValue(), cause);
                        zkCacheClient.delete(group, (String) notification.getKey());
                    }
                }, Executors.newFixedThreadPool(3)))
                .build());
    }
}
