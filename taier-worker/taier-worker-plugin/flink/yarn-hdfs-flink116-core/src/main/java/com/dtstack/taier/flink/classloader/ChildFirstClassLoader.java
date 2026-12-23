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

package com.dtstack.taier.flink.classloader;

import org.apache.flink.util.FlinkUserCodeClassLoader;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 用户代码加载器：URL 优先，但被 {@code classloader.child-first-patterns} 点名的类
 * 即使命中 parent-first 前缀，也从用户包（chunjun-core）加载。
 *
 * <p>这是 1.12 插件里 {@code org.apache.flink.util.ChildFirstClassLoader} 的等价实现，
 * 1.16 版缺少这套机制：Flink 的 {@code classloader.parent-first-patterns.default} 里含
 * {@code org.apache.flink.}，而 1.16 的原生加载器只支持按前缀判定 parent-first，
 * 无法为 {@code org.apache.flink.streaming.api.graph.StreamGraph} 等类单独指定用户包优先。</p>
 *
 * <p>判定顺序与 1.12 一致：</p>
 *
 * <ol>
 *   <li>先在已加载表里查
 *   <li>命中 child-first 名单的类直接走 {@code findClass}（用户包）
 *   <li>其余类先按 parent-first 前缀判定，命中就交给父加载器
 *   <li>都不命中时先找自己的 URL，找不到再回落到父加载器（与官方 child-first 行为一致）
 * </ol>
 */
public class ChildFirstClassLoader extends FlinkUserCodeClassLoader {

    /** 必须走父加载器的类前缀，来自 {@code CoreOptions.getParentFirstLoaderPatterns} */
    private final String[] alwaysParentFirstPatterns;

    /** 必须走用户包的类全限定名，来自 {@code classloader.child-first-patterns} */
    private final Set<String> childFirstPatterns;

    public ChildFirstClassLoader(
            URL[] urls,
            ClassLoader parent,
            String[] alwaysParentFirstPatterns,
            Collection<String> childFirstPatterns,
            Consumer<Throwable> classLoadingExceptionHandler) {
        super(urls, parent, classLoadingExceptionHandler);
        this.alwaysParentFirstPatterns =
                alwaysParentFirstPatterns == null ? new String[0] : alwaysParentFirstPatterns;
        this.childFirstPatterns = childFirstPatterns == null || childFirstPatterns.isEmpty()
                ? Collections.<String>emptySet()
                : new HashSet<>(childFirstPatterns);
    }

    @Override
    protected Class<?> loadClassWithoutExceptionHandling(String name, boolean resolve)
            throws ClassNotFoundException {
        Class<?> clazz = findLoadedClass(name);

        if (clazz == null) {
            if (!childFirstPatterns.contains(name)) {
                for (String pattern : alwaysParentFirstPatterns) {
                    if (name.startsWith(pattern)) {
                        return super.loadClassWithoutExceptionHandling(name, resolve);
                    }
                }
            }
            try {
                clazz = findClass(name);
            } catch (ClassNotFoundException e) {
                // 用户包里没有这个类，交回给父加载器，行为与官方 child-first 一致
                clazz = super.loadClassWithoutExceptionHandling(name, resolve);
            }
        }

        if (resolve) {
            resolveClass(clazz);
        }
        return clazz;
    }

    @Override
    public URL getResource(String name) {
        URL resource = findResource(name);
        return resource != null ? resource : super.getResource(name);
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        final List<URL> result = new ArrayList<>();
        Enumeration<URL> ownResources = findResources(name);
        while (ownResources.hasMoreElements()) {
            result.add(ownResources.nextElement());
        }
        Enumeration<URL> parentResources = getParent().getResources(name);
        while (parentResources.hasMoreElements()) {
            result.add(parentResources.nextElement());
        }
        final Iterator<URL> iterator = result.iterator();
        return new Enumeration<URL>() {
            @Override
            public boolean hasMoreElements() {
                return iterator.hasNext();
            }

            @Override
            public URL nextElement() {
                return iterator.next();
            }
        };
    }
}
