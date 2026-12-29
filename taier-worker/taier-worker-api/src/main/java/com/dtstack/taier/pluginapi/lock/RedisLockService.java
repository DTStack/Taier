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

package com.dtstack.taier.pluginapi.lock;

import com.dtstack.taier.pluginapi.leader.LockService;
import com.dtstack.taier.pluginapi.leader.LockServiceException;
import com.dtstack.taier.pluginapi.leader.LockTimeoutException;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Redis-backed lock service. The hosting service supplies its own RedissonClient.
 */
public class RedisLockService implements LockService {

    private static final int DEFAULT_WAIT_SECONDS = 5;
    private static final String LOCK_PREFIX = "taier:lock:";

    private final RedissonClient redissonClient;

    public RedisLockService(RedissonClient redissonClient) {
        this.redissonClient = Objects.requireNonNull(redissonClient, "redissonClient");
    }

    @Override
    public void execWithLock(String lockName, Runnable runnable) {
        Objects.requireNonNull(runnable, "runnable");
        if (!tryLock(lockName, DEFAULT_WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new LockTimeoutException("Lock " + lockName + " timeout.");
        }
        try {
            runnable.run();
        } finally {
            release(lockName);
        }
    }

    @Override
    public boolean tryLock(String lockName, int time, TimeUnit timeUnit) {
        if (time < 0) {
            throw new IllegalArgumentException("time must not be negative");
        }
        Objects.requireNonNull(timeUnit, "timeUnit");
        try {
            // Without a fixed lease, Redisson renews the lock while this client is alive.
            return getLock(lockName).tryLock(time, timeUnit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockServiceException("Interrupted while acquiring lock " + lockName, e);
        } catch (RuntimeException e) {
            throw new LockServiceException("Failed to acquire lock " + lockName, e);
        }
    }

    @Override
    public void release(String lockName) {
        try {
            // Redisson checks the owner thread; another thread cannot release this lock.
            getLock(lockName).unlock();
        } catch (RuntimeException e) {
            throw new LockServiceException("Failed to release lock " + lockName, e);
        }
    }

    private RLock getLock(String lockName) {
        if (lockName == null || lockName.trim().isEmpty()) {
            throw new IllegalArgumentException("lockName must not be blank");
        }
        return redissonClient.getLock(LOCK_PREFIX + lockName);
    }
}
