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

package com.dtstack.taier.develop.service.template.bulider.reader;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.common.util.DataSourceUtils;
import com.dtstack.taier.dao.domain.DsInfo;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.dtstack.taier.develop.common.template.Reader;
import com.dtstack.taier.develop.dto.devlop.ColumnDTO;
import com.dtstack.taier.develop.dto.devlop.ConnectionDTO;
import com.dtstack.taier.develop.dto.devlop.TaskResourceParam;
import com.dtstack.taier.develop.service.datasource.impl.DsInfoService;
import com.dtstack.taier.develop.service.template.kingbase.KingbaseReader;
import com.dtstack.taier.develop.service.template.rdbms.RdbmsPollReaderParam;
import com.dtstack.taier.develop.utils.JsonUtils;
import com.dtstack.taier.develop.utils.develop.sync.util.ColumnUtil;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang.StringUtils;
import org.springframework.stereotype.Component;

@Component
public class KingbaseReaderBuilder implements DaReaderBuilder {
    private final DsInfoService dsInfoService;

    public KingbaseReaderBuilder(DsInfoService dsInfoService) {
        this.dsInfoService = dsInfoService;
    }

    @Override
    public DataSourceType getDataSourceType() {
        return DataSourceType.KINGBASE8;
    }

    @Override
    public Map<String, Object> getParserSourceMap(Map<String, Object> sourceMap) {
        RdbmsPollReaderParam parsed = JsonUtils.objectToObject(sourceMap, RdbmsPollReaderParam.class);
        if (StringUtils.isBlank(parsed.getSplitPK())) {
            parsed.setSplitPK(MapUtils.getString(sourceMap, "split"));
        }
        return JsonUtils.objectToMap(parsed);
    }

    @Override
    public void setReaderJson(TaskResourceParam param) {
        Map<String, Object> source = param.getSourceMap();
        Long id = Long.valueOf(source.get("sourceId").toString());
        DsInfo data = dsInfoService.getOneById(id);
        source.put("source", data);
        source.put("sourceIds", Collections.singletonList(id));
        source.put("type", data.getDataTypeCode());
        source.put("dataName", data.getDataName());
    }

    @Override
    public Reader daReaderBuild(TaskResourceParam param) {
        setReaderJson(param);
        Map<String, Object> source = param.getSourceMap();
        DsInfo data = (DsInfo) source.get("source");
        JSONObject config = DataSourceUtils.getDataSourceJson(data.getDataJson());
        RdbmsPollReaderParam options = JsonUtils.objectToObject(source, RdbmsPollReaderParam.class);
        ConnectionDTO connection = new ConnectionDTO();
        connection.setJdbcUrl(Collections.singletonList(DataSourceUtils.getJdbcUrl(config)));
        connection.setSchema(options.getSchema());
        connection.setTable(Collections.singletonList(StringUtils.defaultIfBlank(
                options.getTableName(), MapUtils.getString(source, "table"))));

        KingbaseReader reader = new KingbaseReader();
        reader.setConnection(Collections.singletonList(connection));
        reader.setUsername(DataSourceUtils.getJdbcUsername(config));
        reader.setPassword(DataSourceUtils.getJdbcPassword(config));
        reader.setSourceIds(Collections.singletonList(Long.valueOf(source.get("sourceId").toString())));
        reader.setWhere(options.getWhere());
        reader.setSplitPk(options.getSplitPK());
        reader.setExtralConfig(options.getExtralConfig());
        reader.setIncreColumn(StringUtils.defaultString(options.getIncreColumn()));
        reader.setStartLocation(StringUtils.defaultString(options.getStartLocation()));
        reader.setPolling(null);
        List<JSONObject> columns = ColumnUtil.getColumns(options.getColumn(), reader.pluginName());
        reader.setColumn(JSONArray.parseArray(JSON.toJSONString(columns), ColumnDTO.class));
        Map<String, Object> settings = param.getSettingMap();
        if (settings != null && settings.get("restoreColumnName") != null) {
            for (int i = 0; i < columns.size(); i++) {
                if (settings.get("restoreColumnName").equals(columns.get(i).getString("name"))) {
                    settings.put("restoreColumnIndex", i);
                    break;
                }
            }
        }
        return reader;
    }
}
