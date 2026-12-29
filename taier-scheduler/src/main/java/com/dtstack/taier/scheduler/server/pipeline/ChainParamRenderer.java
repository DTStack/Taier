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

package com.dtstack.taier.scheduler.server.pipeline;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 普通任务参数替换后，替换已声明的 DAG 输入参数。 */
public final class ChainParamRenderer {
    private static final Pattern TOKEN = Pattern.compile(
            "\\$\\{([A-Za-z_][A-Za-z0-9_]*)}(?:\\[(\\d+)])?(?:\\[(\\d+)])?");

    private ChainParamRenderer() {
    }

    @FunctionalInterface
    public interface InputLookup {
        /** 行号为空时取整列，列号为空时按无下标引用处理。 */
        String resolve(String name, Integer row, Integer column);
    }

    public static String render(String script, Set<String> inputs, InputLookup lookup) {
        if (script == null || inputs.isEmpty()) {
            return script;
        }
        Matcher matcher = TOKEN.matcher(script);
        StringBuffer rendered = new StringBuffer();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!inputs.contains(name)) {
                continue;
            }
            Integer first = parseIndex(matcher.group(2));
            Integer second = parseIndex(matcher.group(3));
            Integer row = second == null ? null : first;
            Integer column = second == null ? first : second;
            String value = lookup.resolve(name, row, column);
            if (value == null) {
                throw new IllegalStateException("Missing DAG input value: " + name);
            }
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(rendered).toString();
    }

    private static Integer parseIndex(String index) {
        return index == null ? null : Integer.valueOf(index);
    }
}
