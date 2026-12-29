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

package com.dtstack.taier.scheduler.cache.component;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.TypeReference;
import org.apache.commons.collections.MapUtils;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Shared Redis cache without per-node copies or invalidation subscriptions. */
public class RedisBaseComponentConfigCache extends BaseComponentCache {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisBaseComponentConfigCache.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<Map<String, Object>>() { };

    private final RedissonClient redissonClient;
    private final long ttlSeconds;
    private final String generationKey;
    private final String dataPrefix;

    public RedisBaseComponentConfigCache(RedissonClient redissonClient, long ttlSeconds, String namespace) {
        this.redissonClient = redissonClient;
        this.ttlSeconds = ttlSeconds;
        this.generationKey = namespace + ":cache:component:generation";
        this.dataPrefix = namespace + ":cache:component:v1:";
    }

    @Override
    public Map<String, Object> getOrLoad(String key, Supplier<Map<String, Object>> loader) {
        String generation = null;
        try {
            generation = currentGeneration();
            String json = dataBucket(generation, key).get();
            if (json != null) {
                Map<String, Object> cached = JSON.parseObject(json, MAP_TYPE);
                if (cached != null) {
                    return cached;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Failed to read component configuration from Redis; loading from MySQL", e);
            generation = null;
        }

        // Use the generation captured before the DB read. A concurrent invalidation
        // makes this write unreachable instead of repopulating the new generation.
        Map<String, Object> loaded = loader.get();
        if (loaded == null) {
            loaded = Collections.emptyMap();
        }
        if (generation != null && MapUtils.isNotEmpty(loaded)) {
            try {
                dataBucket(generation, key).set(JSON.toJSONString(loaded), ttlSeconds, TimeUnit.SECONDS);
            } catch (RuntimeException e) {
                LOGGER.warn("Failed to write component configuration to Redis", e);
            }
        }
        return loaded;
    }

    @Override
    public void invalidateAll() {
        generationBucket().set(UUID.randomUUID().toString());
    }

    private String currentGeneration() {
        RBucket<String> bucket = generationBucket();
        String generation = bucket.get();
        if (generation == null) {
            String candidate = UUID.randomUUID().toString();
            generation = bucket.setIfAbsent(candidate) ? candidate : bucket.get();
            if (generation == null) {
                throw new IllegalStateException("Redis component cache generation disappeared");
            }
        }
        return generation;
    }

    private RBucket<String> generationBucket() {
        return redissonClient.getBucket(generationKey, StringCodec.INSTANCE);
    }

    private RBucket<String> dataBucket(String generation, String key) {
        String encodedKey = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(key.getBytes(StandardCharsets.UTF_8));
        return redissonClient.getBucket(dataPrefix + generation + ":" + encodedKey, StringCodec.INSTANCE);
    }
}
