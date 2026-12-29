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

package com.dtstack.taier.flink;

import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.streaming.api.functions.source.RichParallelSourceFunction;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** 长运行的最小 Flink 用户作业，同时提供 MR/Jar E2E 用的临时用户包。 */
public final class Flink116E2EJarJob {

    private Flink116E2EJarJob() {
    }

    public static void main(String[] args) throws Exception {
        StreamExecutionEnvironment environment = StreamExecutionEnvironment.getExecutionEnvironment();
        environment.addSource(new RichParallelSourceFunction<String>() {
            private volatile boolean running = true;
            private long sequence;

            @Override
            public void run(SourceContext<String> context) throws Exception {
                while (running) {
                    context.collect("flink116-e2e-jar-" + sequence++);
                    Thread.sleep(1000L);
                }
            }

            @Override
            public void cancel() {
                running = false;
            }
        }).print();
        environment.execute("flink116-e2e-jar");
    }

    /** 只打包本作业 class；Flink API 由集群提供，因此此包保持最小且可复现。 */
    public static Path createFixtureJar() throws IOException {
        Path jar = Files.createTempFile("flink116-e2e-jar-job-", ".jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            addClassEntry(Flink116E2EJarJob.class.getResourceAsStream(
                            "/com/dtstack/taier/flink/Flink116E2EJarJob.class"),
                    output,
                    "/com/dtstack/taier/flink/Flink116E2EJarJob.class",
                    "com/dtstack/taier/flink/Flink116E2EJarJob.class");
            addClassEntry(Flink116E2EJarJob.class.getResourceAsStream(
                            "/com/dtstack/taier/flink/Flink116E2EJarJob$1.class"),
                    output,
                    "/com/dtstack/taier/flink/Flink116E2EJarJob$1.class",
                    "com/dtstack/taier/flink/Flink116E2EJarJob$1.class");
        }
        jar.toFile().deleteOnExit();
        return jar;
    }

    private static void addClassEntry(
            InputStream input, JarOutputStream output, String resource, String entryName) throws IOException {
        if (input == null) {
            throw new IOException("Cannot find test job class resource: " + resource);
        }
        try (InputStream source = input) {
            output.putNextEntry(new JarEntry(entryName));
            byte[] buffer = new byte[8192];
            int length;
            while ((length = source.read(buffer)) >= 0) {
                output.write(buffer, 0, length);
            }
            output.closeEntry();
        }
    }
}
