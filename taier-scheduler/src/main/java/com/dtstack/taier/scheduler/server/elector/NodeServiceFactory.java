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

import com.dtstack.taier.common.env.EnvironmentContext;
import com.dtstack.taier.scheduler.server.FailoverStrategy;
import com.dtstack.taier.scheduler.server.listener.PluginLeaderElectionService;
import com.dtstack.taier.scheduler.zookeeper.ZkService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Creates only the node service selected at startup. */
@Configuration
public class NodeServiceFactory {

    @Bean
    @ConditionalOnProperty(name = "node.service.use.elector", havingValue = "false", matchIfMissing = true)
    public ZkService zkService() {
        return new ZkService();
    }

    @Bean
    @ConditionalOnProperty(name = "node.service.use.elector", havingValue = "true")
    public PluginLeaderElectionService pluginLeaderElectionService(
            EnvironmentContext environmentContext,
            ObjectProvider<FailoverStrategy> failoverStrategyProvider) {
        return new PluginLeaderElectionService(environmentContext, failoverStrategyProvider);
    }
}
