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

import com.dtstack.taier.common.env.EnvironmentContext;
import com.dtstack.taier.scheduler.utils.PathUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.framework.api.CuratorWatcher;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.apache.zookeeper.data.Stat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** ZooKeeper watcher client used only by the local component cache. */
@Component
@ConditionalOnProperty(name = "taier.cache.backend", havingValue = "zookeeper", matchIfMissing = true)
public class ZkCacheClient implements InitializingBean, DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(ZkCacheClient.class);
    private static final String CACHE_ROOT = "taier";

    private final EnvironmentContext environmentContext;
    private CuratorFramework zkClient;

    public ZkCacheClient(EnvironmentContext environmentContext) {
        this.environmentContext = environmentContext;
    }

    @Override
    public void afterPropertiesSet() {
        String address = environmentContext.getNodeZkAddress();
        if (StringUtils.isBlank(address)) {
            throw new IllegalStateException("taier.cache.backend=zookeeper requires nodeZkAddress");
        }
        // The old cache used a root-level Curator client and /taier/... paths.
        String hosts = address.split("/", 2)[0].trim();
        if (StringUtils.isBlank(hosts)) {
            throw new IllegalStateException("Invalid nodeZkAddress for zookeeper cache");
        }
        zkClient = CuratorFrameworkFactory.builder()
                .connectString(hosts)
                .retryPolicy(new ExponentialBackoffRetry(1000, 3))
                .connectionTimeoutMs(3000)
                .sessionTimeoutMs(30000)
                .build();
        zkClient.start();
    }

    public void setWatcher(String group, String key, CuratorWatcher watcher) {
        String path = PathUtil.getPath(CACHE_ROOT, group, key);
        try {
            Stat stat = zkClient.checkExists().forPath(path);
            if (stat == null) {
                zkClient.create().creatingParentsIfNeeded().forPath(path);
            }
            zkClient.checkExists().usingWatcher(watcher).forPath(path);
        } catch (Exception e) {
            LOGGER.error("set watcher fail, path:{}", path, e);
        }
    }

    public void delete(String group, String key) {
        String path = PathUtil.getPath(CACHE_ROOT, group, key);
        try {
            Stat stat = zkClient.checkExists().forPath(path);
            if (stat != null) {
                zkClient.delete().guaranteed().forPath(path);
            }
        } catch (Exception e) {
            LOGGER.error("delete zNode fail, path:{}", path, e);
        }
    }

    public void deleteGroup(String group) {
        String path = PathUtil.getPath(CACHE_ROOT, group);
        try {
            Stat stat = zkClient.checkExists().forPath(path);
            if (stat != null) {
                zkClient.delete().deletingChildrenIfNeeded().forPath(path);
            }
        } catch (Exception e) {
            LOGGER.error("delete group zNode fail, path:{}", path, e);
        }
    }

    @Override
    public void destroy() {
        if (zkClient != null) {
            zkClient.close();
        }
    }
}
