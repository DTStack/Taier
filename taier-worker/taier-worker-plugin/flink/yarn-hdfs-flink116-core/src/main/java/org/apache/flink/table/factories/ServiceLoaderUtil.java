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

package org.apache.flink.table.factories;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.ServiceLoader;

/**
 * 为 chunjun FactoryUtil 补齐 1.16.2 移除的 ServiceLoaderUtil，由父加载器提供以避免提交失败。
 *
 * @author qiuyun
 * @version 1.0
 * @date 2026-12-03
 */
public final class ServiceLoaderUtil {

    private ServiceLoaderUtil() {
    }

    public static <T> List<LoadResult<T>> load(Class<T> serviceClass, ClassLoader classLoader) {
        final List<LoadResult<T>> results = new ArrayList<>();
        final Iterator<T> iterator = ServiceLoader.load(serviceClass, classLoader).iterator();
        while (true) {
            try {
                results.add(new LoadResult<>(iterator.next()));
            } catch (NoSuchElementException e) {
                break;
            } catch (Throwable t) {
                results.add(new LoadResult<>(t));
            }
        }
        return results;
    }

    /** Result of loading one service implementation. */
    public static final class LoadResult<T> {

        private final T service;
        private final Throwable error;

        private LoadResult(T service) {
            this.service = service;
            this.error = null;
        }

        private LoadResult(Throwable error) {
            this.service = null;
            this.error = error;
        }

        public boolean hasFailed() {
            return error != null;
        }

        public Throwable getError() {
            return error;
        }

        public T getService() {
            return service;
        }
    }
}
