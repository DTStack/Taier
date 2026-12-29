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

import com.dtstack.taier.datasource.api.dto.source.ISourceDTO;
import com.dtstack.taier.datasource.api.dto.source.RdbmsSourceDTO;
import com.dtstack.taier.datasource.api.exception.SourceException;
import com.dtstack.taier.datasource.api.source.DataBaseType;
import com.dtstack.taier.datasource.plugin.rdbms.ConnFactory;
import org.apache.commons.lang3.StringUtils;

import java.sql.Connection;

public class KingbaseConnFactory extends ConnFactory {

    public KingbaseConnFactory() {
        driverName = DataBaseType.KINGBASE8.getDriverClassName();
        testSql = "SELECT 1";
    }

    @Override
    public Connection getConn(ISourceDTO source) throws Exception {
        if (!(source instanceof RdbmsSourceDTO) ||
                !StringUtils.startsWith(((RdbmsSourceDTO) source).getUrl(), "jdbc:kingbase8:")) {
            throw new SourceException("Expected a KingbaseES8 JDBC URL");
        }
        return super.getConn(source);
    }

    @Override
    protected String getCreateProcHeader(String procName) {
        return "CREATE PROCEDURE " + KingbaseIdentifiers.quote(procName) + " AS ";
    }
}
