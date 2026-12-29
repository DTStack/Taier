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
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package com.dtstack.taier.datasource.plugin.kingbase;

import com.dtstack.taier.datasource.api.dto.SqlQueryDTO;
import com.dtstack.taier.datasource.api.dto.source.KingbaseSourceDTO;
import org.junit.Test;

import com.dtstack.taier.datasource.api.enums.MatchType;
import java.lang.reflect.Proxy;
import java.sql.DatabaseMetaData;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;

public class KingbaseClientTest {

    @Test
    public void metadataUsesSelectedSchemaAndQuotesRawColumnAndTableNames() {
        KingbaseSourceDTO source = KingbaseSourceDTO.builder().schema("public").build();
        SqlQueryDTO query = SqlQueryDTO.builder()
                .schema("Finance")
                .tableName("ledger.2026")
                .columns(Arrays.asList("Order", "item\"name"))
                .build();

        assertEquals("SELECT \"Order\", \"item\"\"name\" FROM \"Finance\".\"ledger.2026\" WHERE 1=2",
                new KingbaseClient().getQueryColumnSql(query, source));
    }

    @Test
    public void previewAcceptsQualifiedNameReturnedByAllSchemaListing() {
        String qualifiedName = "\"North.America\".\"April \"\"Ledger\"\"\"";
        SqlQueryDTO query = SqlQueryDTO.builder().tableName(qualifiedName).build();

        assertEquals("select * from " + qualifiedName,
                new PreviewClient().previewSql(KingbaseSourceDTO.builder().build(), query));
    }

    @Test
    public void previewUsesConfiguredSchemaWhenQueryOmitsIt() {
        KingbaseSourceDTO source = KingbaseSourceDTO.builder().schema("Retail").build();
        SqlQueryDTO query = SqlQueryDTO.builder().tableName("orders").build();

        assertEquals("select * from \"Retail\".\"orders\"", new PreviewClient().previewSql(source, query));
    }

    @Test
    public void qualifiedListingWithSelectedSchemaDoesNotDuplicateOwner() {
        String qualified = KingbaseIdentifiers.table("North.America", "April \"Ledger\"");
        assertEquals(qualified, KingbaseIdentifiers.table("North.America", qualified));
        assertEquals("\"public\".\"public.orders\"", KingbaseIdentifiers.table("public", "public.orders"));
    }

    @Test
    public void literalSearchEscapesOnlyUserInput() throws Exception {
        DatabaseMetaData meta = (DatabaseMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
                    assertEquals("getSearchStringEscape", method.getName());
                    return "\\";
                });
        KingbaseClient client = new KingbaseClient();
        String literal = "a\\_b\\%c\\\\d";
        SqlQueryDTO query = SqlQueryDTO.builder().tableNamePattern("a_b%c\\d").build();
        assertEquals("%" + literal + "%", client.tablePattern(meta, query));
        query.setMatchType(MatchType.PREFIX);
        assertEquals(literal + "%", client.tablePattern(meta, query));
        query.setMatchType(MatchType.SUFFIX);
        assertEquals("%" + literal, client.tablePattern(meta, query));
        query.setMatchType(MatchType.ALL);
        assertEquals(literal, client.tablePattern(meta, query));
        assertEquals("a_b%c\\d", query.getTableNamePattern());
        assertEquals("%", client.tablePattern(meta, null));
    }

    @Test
    public void excludesSystemSchemas() {
        assertEquals(false, KingbaseClient.isUserSchema("SYS_CATALOG"));
        assertEquals(false, KingbaseClient.isUserSchema("pg_temp_1"));
        assertEquals(true, KingbaseClient.isUserSchema("Finance"));
    }

    private static class PreviewClient extends KingbaseClient {
        String previewSql(KingbaseSourceDTO source, SqlQueryDTO query) {
            return dealSql(source, query);
        }
    }
}
