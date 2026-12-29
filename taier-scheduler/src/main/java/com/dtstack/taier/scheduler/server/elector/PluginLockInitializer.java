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

package com.dtstack.taier.scheduler.server.elector;

import com.dtstack.taier.pluginapi.leader.LeaderNode;
import com.dtstack.taier.pluginapi.lock.RedisLockService;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** Installs the Redis lock before the plugin node service is created. */
@Component
@Lazy(false)
@ConditionalOnProperty(name = "node.service.use.elector", havingValue = "true")
public class PluginLockInitializer implements InitializingBean {

    private final ObjectProvider<RedissonClient> redissonClientProvider;

    public PluginLockInitializer(ObjectProvider<RedissonClient> redissonClientProvider) {
        this.redissonClientProvider = redissonClientProvider;
    }

    @Override
    public void afterPropertiesSet() {
        RedissonClient redissonClient = redissonClientProvider.getIfAvailable();
        if (redissonClient == null) {
            throw new IllegalStateException("node.service.use.elector=true requires taier.lock.redis.address");
        }
        LeaderNode.getInstance().setLockService(new RedisLockService(redissonClient));
        LeaderNode.getInstance().finishInit();
    }
}
