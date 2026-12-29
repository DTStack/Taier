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

package com.dtstack.taier.develop.service.template.bulider.writer;

import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.dtstack.taier.develop.dto.devlop.TaskResourceParam;
import com.dtstack.taier.develop.service.datasource.impl.DsInfoService;
import com.dtstack.taier.develop.service.template.kingbase.KingbaseWriter;
import com.dtstack.taier.develop.service.template.rdbms.RDBWriter;
import com.dtstack.taier.develop.service.template.rdbms.RDBWriterParam;
import com.dtstack.taier.develop.utils.JsonUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class KingbaseWriterBuilder extends AbsRDBWriterBuilder {

    private final DsInfoService dataSourceAPIClient;

    public KingbaseWriterBuilder(DsInfoService dataSourceAPIClient) {
        this.dataSourceAPIClient = dataSourceAPIClient;
    }

    @Override
    public DsInfoService getDataSourceAPIClient() {
        return dataSourceAPIClient;
    }

    @Override
    public RDBWriter getRDBWriter() {
        return new KingbaseWriter();
    }

    @Override
    public RDBWriterParam getRDBWriterParam(TaskResourceParam param) {
        RDBWriterParam target = JsonUtils.objectToObject(param.getTargetMap(), RDBWriterParam.class);
        if ("replace".equalsIgnoreCase(target.getWriteMode())) {
            Map<String, Object> source = param.getSourceMap();
            String sourceTable = StringUtils.defaultIfBlank(MapUtils.getString(source, "tableName"),
                    MapUtils.getString(source, "table"));
            if (source != null && MapUtils.getString(param.getTargetMap(), "sourceId", "").equals(MapUtils.getString(source, "sourceId"))
                    && StringUtils.equals(target.getTable(), sourceTable)
                    && StringUtils.equals(target.getSchema(), MapUtils.getString(source, "schema"))) {
                throw new TaierDefineException("Kingbase 全量覆盖的源表和目标表不能相同");
            }
            // ChunJun Kingbase does not implement REPLACE. Run the clear after user pre-SQL.
            String truncate = "TRUNCATE TABLE " + quote(target.getSchema()) + "." + quote(target.getTable());
            String preSql = StringUtils.trimToEmpty(target.getPreSql());
            target.setPreSql(preSql + (preSql.isEmpty() || preSql.endsWith(";") ? "" : ";") + truncate);
            target.setWriteMode("insert");
        }
        return target;
    }

    private static String quote(String name) {
        // AbsRDBWriterBuilder splits pre-SQL on semicolons before submission.
        if (StringUtils.isBlank(name) || name.indexOf(';') >= 0 || name.indexOf('\0') >= 0) {
            throw new TaierDefineException("Kingbase 全量覆盖需要有效的模式名和表名，且不能包含分号");
        }
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    @Override
    public void preWriterJson(TaskResourceParam param) {

    }

    @Override
    public DataSourceType getDataSourceType() {
        return DataSourceType.KINGBASE8;
    }
}
