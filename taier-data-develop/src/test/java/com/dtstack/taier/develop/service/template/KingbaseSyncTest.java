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

package com.dtstack.taier.develop.service.template;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.dao.domain.DsInfo;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.dtstack.taier.develop.dto.devlop.TaskResourceParam;
import com.dtstack.taier.develop.service.datasource.impl.DsInfoService;
import com.dtstack.taier.develop.service.template.bulider.reader.KingbaseReaderBuilder;
import com.dtstack.taier.develop.service.template.bulider.writer.KingbaseWriterBuilder;
import com.dtstack.taier.develop.service.template.kingbase.KingbaseReader;
import com.dtstack.taier.develop.service.template.kingbase.KingbaseWriter;
import org.junit.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class KingbaseSyncTest {
    @Test
    public void buildsWizardReaderAndWriter() throws Exception {
        DsInfoService service = mock(DsInfoService.class);
        DsInfo ds = new DsInfo();
        ds.setDataTypeCode(DataSourceType.KINGBASE8.getVal());
        ds.setDataJson(JSON.parseObject("{jdbcUrl:'jdbc:kingbase8://db:54321/test',username:'tester',password:'pwd'}").toJSONString());
        when(service.getOneById(7L)).thenReturn(ds);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().registerSingleton("dsInfoService", service);
            context.register(KingbaseReaderBuilder.class, KingbaseWriterBuilder.class, SyncBuilderFactory.class);
            context.refresh();
            SyncBuilderFactory factory = context.getBean(SyncBuilderFactory.class);
            TaskResourceParam task = new TaskResourceParam();
            String fields = "{type:40,sourceId:7,schema:'sales',table:'orders',column:[{key:'id',type:'INT'}]}";
            JSONObject source = JSON.parseObject(fields);
            source.put("split", "id");
            task.setSettingMap(JSON.parseObject("{restoreColumnName:'id'}"));
            KingbaseReaderBuilder builder = (KingbaseReaderBuilder) factory.getReadBuilder(DataSourceType.KINGBASE8);
            task.setSourceMap(builder.getParserSourceMap(source));
            KingbaseReader reader = (KingbaseReader) builder.daReaderBuild(task);
            assertEquals("kingbasereader", reader.toReaderJson().getString("name"));
            assertEquals("id", reader.toReaderJson().getJSONObject("parameter")
                    .getJSONArray("column").getJSONObject(0).getString("name"));
            assertEquals("sales", reader.getConnection().get(0).getSchema());
            assertEquals(Collections.singletonList("orders"), reader.getConnection().get(0).getTable());
            assertEquals("id", reader.getSplitPk());
            assertEquals(0, task.getSettingMap().get("restoreColumnIndex"));
            task.setTargetMap(JSON.parseObject(fields));
            task.getTargetMap().put("writeMode", "insert");
            KingbaseWriter writer = (KingbaseWriter) factory.getWriterBuilder(DataSourceType.KINGBASE8).daWriterBuild(task);
            assertEquals("kingbasewriter", writer.toWriterJson().getString("name"));
            assertEquals("id", writer.toWriterJson().getJSONObject("parameter")
                    .getJSONArray("column").getJSONObject(0).getString("name"));
            assertEquals("insert", writer.getWriteMode());
            assertEquals(Collections.emptyList(), writer.getPreSql());
            JSONObject connection = (JSONObject) writer.getConnection().get(0);
            assertEquals("sales", connection.getString("schema"));
            assertEquals(Collections.singletonList("orders"), connection.get("table"));
            assertEquals("jdbc:kingbase8://db:54321/test", connection.getString("jdbcUrl"));
            task.setTargetMap(JSON.parseObject(fields));
            task.getTargetMap().put("table", "Order\"Copy");
            task.getTargetMap().put("writeMode", "replace");
            task.getTargetMap().put("preSql", "SELECT 1;");
            task.getTargetMap().put("postSql", "SELECT 2");
            KingbaseWriter overwrite = (KingbaseWriter) factory.getWriterBuilder(DataSourceType.KINGBASE8).daWriterBuild(task);
            JSONObject output = overwrite.toWriterJson().getJSONObject("parameter");
            assertEquals("insert", output.getString("writeMode"));
            assertEquals(Arrays.asList("SELECT 1", "TRUNCATE TABLE \"sales\".\"Order\"\"Copy\""), output.get("preSql"));
            assertEquals(Collections.singletonList("SELECT 2"), output.get("postSql"));
            assertEquals("replace", task.getTargetMap().get("writeMode"));
        }
    }

    @Test(expected = TaierDefineException.class)
    public void rejectsOverwriteOfSourceTable() {
        TaskResourceParam task = new TaskResourceParam();
        task.setSourceMap(JSON.parseObject("{sourceId:7,schema:'sales',tableName:'orders'}"));
        task.setTargetMap(JSON.parseObject("{sourceId:7,schema:'sales',table:'orders',writeMode:'replace'}"));
        new KingbaseWriterBuilder(null).getRDBWriterParam(task);
    }

    @Test
    public void generatesOverwriteWithoutUserSql() {
        TaskResourceParam task = new TaskResourceParam();
        task.setTargetMap(JSON.parseObject("{sourceId:7,schema:'public',table:'ws_src1',writeMode:'replace'}"));
        assertEquals("TRUNCATE TABLE \"public\".\"ws_src1\"",
                new KingbaseWriterBuilder(null).getRDBWriterParam(task).getPreSql());
    }
}
