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
import org.apache.commons.collections.MapUtils;

import java.util.Collections;
import java.util.Map;
import java.util.function.Supplier;

/** Compatibility adapter for the existing local cache and ZooKeeper watcher. */
public class LocalZkBaseComponentConfigCache extends BaseComponentCache {

    private static final String GROUP = "component";

    private final LocalCacheUtil localCacheUtil;
    private final long ttlMillis;

    public LocalZkBaseComponentConfigCache(LocalCacheUtil localCacheUtil, long ttlMillis) {
        this.localCacheUtil = localCacheUtil;
        this.ttlMillis = ttlMillis;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> getOrLoad(String key, Supplier<Map<String, Object>> loader) {
        Map<String, Object> cached = (Map<String, Object>) localCacheUtil.get(GROUP, key);
        if (MapUtils.isNotEmpty(cached)) {
            return cached;
        }
        Map<String, Object> loaded = loader.get();
        if (loaded == null) {
            loaded = Collections.emptyMap();
        }
        localCacheUtil.put(GROUP, key, loaded, ttlMillis);
        return loaded;
    }

    @Override
    public void invalidateAll() {
        localCacheUtil.removeGroup(GROUP);
    }
}
