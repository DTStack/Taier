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

package com.dtstack.taier.scheduler.server.listener;

import com.dtstack.taier.elector.client.ElectorClientCache;
import com.dtstack.taier.elector.common.client.heartbeat.IFailoverListener;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatCheckService;
import com.dtstack.taier.elector.common.client.heartbeat.IHeartBeatService;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatch;
import com.dtstack.taier.elector.common.client.leaderlatch.ILeaderLatchListener;
import com.dtstack.taier.elector.common.component.DefaultHeartBeatPath;
import com.dtstack.taier.elector.common.component.HeartBeatCheckSetting;
import com.dtstack.taier.elector.common.dto.config.leaderlatch.LeaderLatchConfig;
import com.dtstack.taier.elector.common.dto.source.IElectorSource;
import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.source.ElectorSourceType;
import com.dtstack.taier.common.env.EnvironmentContext;
import com.dtstack.taier.scheduler.server.FailoverStrategy;
import com.dtstack.taier.scheduler.server.elector.INodeService;
import com.dtstack.taier.scheduler.zookeeper.data.BrokerHeartNode;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Uses the elector plugin for election, heartbeat and failure detection.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PluginLeaderElectionService implements INodeService, ApplicationListener<ApplicationStartedEvent>, DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(PluginLeaderElectionService.class);
    private final EnvironmentContext environmentContext;
    private final ObjectProvider<FailoverStrategy> failoverStrategyProvider;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean master = new AtomicBoolean(false);
    private final IFailoverListener failoverListener = new IFailoverListener() {
        @Override
        public void executeFailover(String nodeIp) {
            if (master.get() && !closed.get()) {
                LOGGER.warn("Detected node failure, starting failover for node: {}", nodeIp);
                failoverStrategyProvider.getObject().dataMigration(nodeIp);
            }
        }

        @Override
        public String getName() {
            return "FailoverListener";
        }
    };

    private volatile ILeaderLatch leaderLatch;
    private volatile IHeartBeatService heartBeatService;
    private volatile IHeartBeatCheckService heartBeatCheckService;

    public PluginLeaderElectionService(EnvironmentContext environmentContext,
                                       ObjectProvider<FailoverStrategy> failoverStrategyProvider) {
        this.environmentContext = environmentContext;
        this.failoverStrategyProvider = failoverStrategyProvider;
    }

    @Override
    public void onApplicationEvent(ApplicationStartedEvent event) {
        if (!started.compareAndSet(false, true)) {
            return;
        }

        try {
            ElectorClientCache.setPluginDir(environmentContext.getElectorPluginLibsPath());
            ElectorSourceType sourceType = ElectorSourceType.fromName(environmentContext.getElectorSourceType());

            initElectorClients(sourceType.getPluginName(),getElectorSource(sourceType));

            heartBeatService.startSendHeartBeat(environmentContext.getLocalAddress(), getHeartBeatPath());
            leaderLatch.addListener(new ILeaderLatchListener() {
                @Override
                public void isLeader() {
                    changeMaster(true);
                }

                @Override
                public void notLeader() {
                    changeMaster(false);
                }
            });
            leaderLatch.start(LeaderLatchConfig.builder()
                    .latchPath(environmentContext.getElectorLatchPath())
                    .localAddress(environmentContext.getLocalAddress())
                    .build());
            LOGGER.info("Plugin leader election and heartbeat started: source={}, latchPath={}",
                    sourceType.getName(), environmentContext.getElectorLatchPath());
        } catch (RuntimeException | Error e) {
            destroy();
            throw new IllegalStateException("Failed to start plugin leader election", e);
        }
    }

    private @NotNull DefaultHeartBeatPath getHeartBeatPath() {
        // The heartbeat path template is {prefix}/%s/heart. NodeUtil.getNodeAddress extracts
        // the node address as the 4th segment of that path, so the prefix itself must contain
        // exactly 2 segments; a single-segment prefix such as "/brokers" would resolve the
        // node address to the literal "heart" and break job distribution.
        return new DefaultHeartBeatPath("/taier/brokers");
    }

    private void initElectorClients(String pluginName, IElectorSource source) {
        leaderLatch = ElectorClientCache.getLeaderLatch(pluginName, source);
        heartBeatService = ElectorClientCache.getHeartBeatService(pluginName, source);
        heartBeatCheckService = ElectorClientCache.getHeartBeatCheckService(pluginName, source);
    }

    private synchronized void changeMaster(boolean elected) {
        if (closed.get() || !started.get() || master.get() == elected) {
            return;
        }
        if (elected) {
            failoverStrategyProvider.getObject().setIsMaster(true);
            master.set(true);
            try {
                // The framework clears listeners on stop, so register on every leadership gain.
                heartBeatCheckService.addFailoverListener(failoverListener);
                heartBeatCheckService.start(environmentContext.getLocalAddress(),
                        HeartBeatCheckSetting.builder()
                                .defaultHeartBeatPath(getHeartBeatPath())
                        .build());
            } catch (RuntimeException | Error e) {
                master.set(false);
                failoverStrategyProvider.getObject().setIsMaster(false);
                throw e;
            }
        } else {
            master.set(false);
            failoverStrategyProvider.getObject().setIsMaster(false);
            heartBeatCheckService.stop();
        }
        LOGGER.info("Plugin leader status changed: master={}", elected);
    }

    @Override
    public void destroy() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (this) {
            if (master.getAndSet(false)) {
                failoverStrategyProvider.getObject().setIsMaster(false);
            }
            IHeartBeatCheckService checker = heartBeatCheckService;
            if (checker != null) {
                checker.stop();
            }
        }
        ILeaderLatch latch = leaderLatch;
        if (latch != null) {
            try {
                latch.close();
            } catch (Exception e) {
                LOGGER.warn("Failed to close plugin leader election", e);
            }
        }
        IHeartBeatService heartbeat = heartBeatService;
        if (heartbeat != null) {
            heartbeat.stop();
        }
    }

    @Override
    public String getNodeAddress() {
        return environmentContext.getLocalAddress();
    }

    @Override
    public List<String> getAliveBrokersChildren() {
        IHeartBeatService heartbeat = heartBeatService;
        if (heartbeat == null || !heartbeat.isRunning()) {
            throw new IllegalStateException("Plugin heartbeat is not running");
        }
        return heartbeat.getAllAliveBrokers();
    }

    @Override
    public BrokerHeartNode getBrokerHeartNode(String nodeAddress) {
        // The plugin API exposes membership but not the stored heartbeat record.
        // Match DAGScheduleX's adapter for the legacy failover interface.
        if (getAliveBrokersChildren().contains(nodeAddress)) {
            BrokerHeartNode node = BrokerHeartNode.initBrokerHeartNode();
            node.setSeq(System.currentTimeMillis());
            return node;
        }
        return BrokerHeartNode.initNullBrokerHeartNode();
    }

    @Override
    public void updateSynchronizedLocalBrokerHeartNode(String nodeAddress, BrokerHeartNode source, boolean isCover) {
        // The plugin API does not expose an update operation for heartbeat records.
        LOGGER.info("Plugin heartbeat update is not available for node {}", nodeAddress);
    }

    private IElectorSource getElectorSource(ElectorSourceType sourceType) {
        switch (sourceType) {
            case MySQL:
                String tableName = environmentContext.getElectorMysqlTableName();
                if (tableName == null || !tableName.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                    throw new IllegalArgumentException("Invalid elector.mysql.tableName: " + tableName);
                }
                return MysqlElectorDTO.builder()
                        .url(environmentContext.getJdbcUrl())
                        .username(environmentContext.getJdbcUser())
                        .password(environmentContext.getJdbcPassword())
                        .tableName(tableName)
                        .build();
            case Zookeeper:
                return ZookeeperELectorDTO.builder()
                        .zkNodeAddress(environmentContext.getNodeZkAddress())
                        .build();
            default:
                throw new IllegalArgumentException("Unsupported elector source type: " + sourceType);
        }
    }





}
