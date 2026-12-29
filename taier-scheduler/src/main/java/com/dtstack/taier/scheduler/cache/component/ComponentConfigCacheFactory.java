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

import com.dtstack.taier.scheduler.utils.LocalCacheUtil;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Chooses one component cache implementation at application startup. */
@Configuration
public class ComponentConfigCacheFactory {

    private static final Logger LOGGER = LoggerFactory.getLogger(ComponentConfigCacheFactory.class);

    @Bean
    public ComponentConfigCache componentConfigCache(
            @Value("${taier.cache.backend:zookeeper}") String backend,
            @Value("${taier.cache.component.ttl-seconds:604800}") long localTtlSeconds,
            @Value("${taier.cache.redis.ttl-seconds:300}") long redisTtlSeconds,
            @Value("${taier.cache.redis.namespace:taier}") String redisNamespace,
            ObjectProvider<LocalCacheUtil> localCacheProvider,
            ObjectProvider<RedissonClient> redissonClientProvider) {
        if (localTtlSeconds <= 0 || localTtlSeconds > Long.MAX_VALUE / 1000) {
            throw new IllegalArgumentException("taier.cache.component.ttl-seconds must be positive");
        }
        if (redisTtlSeconds <= 0) {
            throw new IllegalArgumentException("taier.cache.redis.ttl-seconds must be positive");
        }
        String selected = backend.trim().toLowerCase(Locale.ROOT);
        LOGGER.info("Using component configuration cache backend: {}", selected);
        switch (selected) {
            case "zookeeper":
                return new LocalZkBaseComponentConfigCache(localCacheProvider.getObject(),
                        TimeUnit.SECONDS.toMillis(localTtlSeconds));
            case "redis":
                if (!redisNamespace.matches("[A-Za-z0-9._-]+")) {
                    throw new IllegalArgumentException("taier.cache.redis.namespace must contain only letters, numbers, dots, underscores or hyphens");
                }
                RedissonClient client = redissonClientProvider.getIfAvailable();
                if (client == null) {
                    throw new IllegalStateException("taier.cache.backend=redis requires taier.lock.redis.address");
                }
                return new RedisBaseComponentConfigCache(client, redisTtlSeconds, redisNamespace);
            case "none":
                return new NoopBaseComponentConfigCache();
            default:
                throw new IllegalArgumentException("Unsupported taier.cache.backend: " + backend);
        }
    }
}
