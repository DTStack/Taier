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

import com.dtstack.taier.datasource.api.dto.SqlQueryDTO;
import com.dtstack.taier.datasource.api.dto.TableInfo;
import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;
import com.dtstack.taier.datasource.api.dto.source.RdbmsSourceDTO;
import com.dtstack.taier.datasource.api.exception.SourceException;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.dtstack.taier.datasource.plugin.common.utils.DBUtil;
import com.dtstack.taier.datasource.plugin.rdbms.AbsRdbmsClient;
import com.dtstack.taier.datasource.plugin.rdbms.ConnFactory;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class KingbaseClient extends AbsRdbmsClient {
    private static final Pattern SYSTEM_SCHEMA = Pattern.compile(
            "(?:sys_catalog|pg_catalog|information_schema|(?:pg|sys)_(?:toast|temp)(?:_temp)?(?:_[0-9]+)?)",
            Pattern.CASE_INSENSITIVE);

    @Override
    protected ConnFactory getConnFactory() {
        return new KingbaseConnFactory();
    }

    @Override
    protected DataSourceType getSourceType() {
        return DataSourceType.KINGBASE8;
    }

    @Override
    protected String getShowDbSql() {
        return "SELECT nspname FROM sys_catalog.sys_namespace ORDER BY nspname";
    }

    @Override
    public List<String> getAllDatabases(ISourceDTO source, SqlQueryDTO query) {
        // Taier uses this API to populate the schema selector.
        Connection connection = getCon(source);
        Set<String> schemas = new TreeSet<>();
        try (ResultSet rows = connection.getMetaData().getSchemas()) {
            while (rows.next()) {
                String schema = rows.getString("TABLE_SCHEM");
                if (isUserSchema(schema)) {
                    schemas.add(schema);
                }
            }
            return new ArrayList<>(schemas);
        } catch (SQLException | AbstractMethodError unsupported) {
            // Older drivers may only support the Kingbase catalog query.
            schemas.clear();
        } finally {
            DBUtil.closeDBResources(null, null, connection);
        }
        super.getAllDatabases(source, query).stream().filter(KingbaseClient::isUserSchema).forEach(schemas::add);
        return new ArrayList<>(schemas);
    }

    static boolean isUserSchema(String schema) {
        return StringUtils.isNotBlank(schema) && !SYSTEM_SCHEMA.matcher(schema).matches();
    }

    @Override
    protected String getCurrentDbSql() {
        return "SELECT current_database()";
    }

    @Override
    protected String getCurrentSchemaSql() {
        return "SELECT current_schema()";
    }

    @Override
    protected String getVersionSql() {
        return "SELECT version()";
    }

    @Override
    public List<String> getTableList(ISourceDTO source, SqlQueryDTO query) {
        String schema = StringUtils.defaultIfBlank(getSchema(source, query), null);
        Integer limit = query == null ? null : query.getLimit();
        String[] types = query == null ? new String[]{"TABLE"} : DBUtil.getTableTypes(query);
        List<String> tables = new ArrayList<>();
        Connection connection = getCon(source, query);
        try {
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet rows = meta.getTables(null, exactPattern(meta, schema), tablePattern(meta, query), types)) {
                while ((limit == null || tables.size() < limit) && rows.next()) {
                    String table = rows.getString("TABLE_NAME");
                    if (schema == null) {
                        String owner = rows.getString("TABLE_SCHEM");
                        if (StringUtils.isNotBlank(owner) && !isUserSchema(owner)) {
                            continue;
                        }
                        table = KingbaseIdentifiers.table(owner, table);
                    }
                    tables.add(table);
                }
            }
            return tables;
        } catch (SQLException e) {
            throw new SourceException("Failed to list Kingbase tables", e);
        } finally {
            DBUtil.closeDBResources(null, null, connection);
        }
    }

    @Override
    public List<String> getTableListBySchema(ISourceDTO source, SqlQueryDTO query) {
        return getTableList(source, query);
    }

    // JDBC schema and table arguments are LIKE patterns, even for an exact object lookup.
    String tablePattern(DatabaseMetaData meta, SqlQueryDTO query) throws SQLException {
        if (query == null || StringUtils.isBlank(query.getTableNamePattern())) {
            return "%";
        }
        // Escape the literal search text before adding Taier's match wildcards.
        return addFuzzySign(SqlQueryDTO.builder()
                .tableNamePattern(exactPattern(meta, query.getTableNamePattern()))
                .matchType(query.getMatchType()).build());
    }

    private String exactPattern(DatabaseMetaData meta, String name) throws SQLException {
        if (name == null) {
            return null;
        }
        String escape = meta.getSearchStringEscape();
        if (StringUtils.isEmpty(escape)) {
            return name;
        }
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    @Override
    protected String transferSchemaAndTableName(String schema, String tableName) {
        return KingbaseIdentifiers.table(schema, tableName);
    }

    @Override
    public String getQueryColumnSql(SqlQueryDTO query, RdbmsSourceDTO source) {
        String columns = CollectionUtils.isEmpty(query.getColumns()) ? "*" : query.getColumns().stream()
                .map(KingbaseIdentifiers::quote).collect(Collectors.joining(", "));
        return "SELECT " + columns + " FROM " + transferSchemaAndTableName(source, query) + " WHERE 1=2";
    }

    @Override
    public List<List<Object>> getPreview(ISourceDTO source, SqlQueryDTO query) {
        if (query == null || StringUtils.isBlank(query.getTableName())) {
            return Collections.emptyList();
        }
        return super.getPreview(source, query);
    }

    private TableInfo metadataTable(ISourceDTO source, SqlQueryDTO query, Connection connection) throws SQLException {
        TableInfo table = KingbaseIdentifiers.parseTable(getSchema(source, query), query.getTableName());
        if (table.getSchema() == null) {
            table.setSchema(connection.getSchema());
        }
        return table;
    }

    @Override
    public String getTableMetaComment(ISourceDTO source, SqlQueryDTO query) {
        Connection connection = getCon(source, query);
        try {
            TableInfo table = metadataTable(source, query, connection);
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet rows = meta.getTables(null, exactPattern(meta, table.getSchema()),
                    exactPattern(meta, table.getTableName()), null)) {
                return rows.next() ? StringUtils.defaultString(rows.getString("REMARKS")) : "";
            }
        } catch (SQLException e) {
            throw new SourceException("Failed to read Kingbase table comment", e);
        } finally {
            DBUtil.closeDBResources(null, null, connection);
        }
    }

    @Override
    protected Map<String, String> getColumnComments(RdbmsSourceDTO source, SqlQueryDTO query) {
        Connection connection = getCon(source);
        Map<String, String> comments = new HashMap<>();
        try {
            TableInfo table = metadataTable(source, query, connection);
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet rows = meta.getColumns(null, exactPattern(meta, table.getSchema()),
                    exactPattern(meta, table.getTableName()), null)) {
                while (rows.next()) {
                    comments.put(rows.getString("COLUMN_NAME"), rows.getString("REMARKS"));
                }
            }
            return comments;
        } catch (SQLException e) {
            throw new SourceException("Failed to read Kingbase column comments", e);
        } finally {
            DBUtil.closeDBResources(null, null, connection);
        }
    }
}
