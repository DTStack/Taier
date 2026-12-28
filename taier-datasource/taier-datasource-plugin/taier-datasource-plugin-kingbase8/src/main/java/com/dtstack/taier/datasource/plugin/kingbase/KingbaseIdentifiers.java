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

package com.dtstack.taier.datasource.plugin.kingbase;

import com.dtstack.taier.datasource.api.dto.TableInfo;
import com.dtstack.taier.datasource.api.exception.SourceException;
import com.dtstack.taier.datasource.plugin.common.utils.StringUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;

import java.util.List;

final class KingbaseIdentifiers {

    private static final Pair<Character, Character> QUOTES = Pair.of('"', '"');

    private KingbaseIdentifiers() {
    }

    static String quote(String rawName) {
        if (StringUtils.isEmpty(rawName) || rawName.indexOf('\0') >= 0) {
            throw new SourceException("Invalid empty or NUL-containing Kingbase identifier");
        }
        return "\"" + rawName.replace("\"", "\"\"") + "\"";
    }

    static TableInfo parseTable(String schema, String table) {
        if (StringUtils.isEmpty(table)) {
            throw new SourceException("Kingbase table name is required");
        }
        if (StringUtils.isNotBlank(schema)) {
            // With a separate schema the selector returns the literal table name, including any dots.
            // A raw JDBC table name can contain dots. Only unwrap the fully quoted
            // qualified form emitted by the all-schema listing for this schema.
            String prefix = quote(schema) + ".";
            if (table.startsWith(prefix)) {
                String suffix = table.substring(prefix.length());
                String raw = unquote(suffix);
                if (StringUtils.isNotEmpty(raw) && quote(raw).equals(suffix)) {
                    table = raw;
                }
            }
            return TableInfo.builder().schema(schema).tableName(table).build();
        }
        List<String> parts = StringUtil.splitIgnoreQuota(table, '.', QUOTES);
        if (parts.size() > 2 || parts.stream().anyMatch(String::isEmpty)) {
            throw new SourceException("Expected a table name or a schema-qualified table name");
        }
        String tableName = unquote(parts.get(parts.size() - 1));
        String schemaName = parts.size() == 2 ? unquote(parts.get(0)) : null;
        return TableInfo.builder().schema(schemaName).tableName(tableName).build();
    }

    private static String unquote(String part) {
        if (part.length() >= 2 && part.startsWith("\"") && part.endsWith("\"")) {
            return part.substring(1, part.length() - 1).replace("\"\"", "\"");
        }
        return part;
    }

    static String table(String schema, String tableName) {
        TableInfo name = parseTable(schema, tableName);
        String quotedTable = quote(name.getTableName());
        return name.getSchema() == null ? quotedTable : quote(name.getSchema()) + "." + quotedTable;
    }
}
