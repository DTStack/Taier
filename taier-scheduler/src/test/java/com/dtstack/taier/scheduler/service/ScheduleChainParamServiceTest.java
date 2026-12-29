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

package com.dtstack.taier.scheduler.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.dtstack.taier.common.enums.EParamType;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.enums.EScheduleType;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.dao.domain.ChainParamType;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleJobChainOutputParam;
import com.dtstack.taier.dao.domain.ScheduleJobJob;
import com.dtstack.taier.dao.domain.ScheduleTaskChainParam;
import com.dtstack.taier.dao.dto.ScheduleTaskParamShade;
import com.dtstack.taier.dao.mapper.ScheduleJobChainOutputParamMapper;
import com.dtstack.taier.dao.mapper.ScheduleJobJobMapper;
import com.dtstack.taier.dao.mapper.ScheduleJobMapper;
import com.dtstack.taier.dao.mapper.ScheduleTaskChainParamMapper;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.dtstack.taier.pluginapi.enums.TaskStatus;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ScheduleChainParamServiceTest {

    @Before
    public void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "chain-param-test");
        assistant.setCurrentNamespace(getClass().getName());
        TableInfoHelper.initTableInfo(assistant, ScheduleTaskChainParam.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleJobChainOutputParam.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleJobJob.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleJob.class);
    }

    @Test
    public void testConstantOutputAndDownstreamInput() {
        ScheduleTaskChainParamMapper definitions = mock(ScheduleTaskChainParamMapper.class);
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleJobJobMapper dependencies = mock(ScheduleJobJobMapper.class);
        ScheduleJobMapper jobs = mock(ScheduleJobMapper.class);
        ScheduleChainParamService service = new ScheduleChainParamService(
                definitions, outputs, dependencies, jobs, mock(HiveChainParamService.class));

        ScheduleTaskChainParam output = new ScheduleTaskChainParam();
        output.setType(ChainParamType.OUTPUT);
        output.setOutputParamType(ChainParamType.CONSTANT);
        output.setParamName("region");
        output.setParamCommand("cn-east-1");
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(output));

        ScheduleJob upstream = new ScheduleJob();
        upstream.setJobId("A-001");
        upstream.setTaskId(101L);
        upstream.setTaskType(17);
        upstream.setType(0);
        service.prepare(upstream, new HashMap<>(), Collections.emptyList());

        ArgumentCaptor<ScheduleJobChainOutputParam> row = ArgumentCaptor.forClass(ScheduleJobChainOutputParam.class);
        verify(outputs).insert(row.capture());
        assertEquals("A-001", row.getValue().getJobId());
        assertEquals("cn-east-1", row.getValue().getParamValue());
        assertEquals("cn-east-1", row.getValue().getParamCommand());
        assertEquals(Integer.valueOf(17), row.getValue().getTaskType());
        assertEquals(Integer.valueOf(0), row.getValue().getJobType());

        service.complete("A-001", TaskStatus.FINISHED.getStatus());
        verify(outputs, never()).update(any(), any());
        verify(outputs).delete(any());

        ScheduleTaskChainParam input = new ScheduleTaskChainParam();
        input.setType(ChainParamType.INPUT);
        input.setParamName("source_region");
        input.setFatherTaskId(101L);
        input.setFatherParamName("region");
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(input));
        ScheduleJobJob dependency = new ScheduleJobJob();
        dependency.setParentJobKey("A-key");
        when(dependencies.selectList(any())).thenReturn(Collections.singletonList(dependency));
        when(jobs.selectOne(any())).thenReturn(upstream);
        when(outputs.selectOne(any())).thenReturn(row.getValue());

        ScheduleJob downstream = new ScheduleJob();
        downstream.setJobId("B-001");
        downstream.setTaskId(102L);
        downstream.setTaskType(EScheduleJobType.SPARK_SQL.getType());
        downstream.setJobKey("B-key");
        Map<String, Object> action = new HashMap<>();
        action.put("sqlText", "SELECT '${source_region}'");
        ScheduleTaskParamShade duplicate = new ScheduleTaskParamShade();
        duplicate.setType(EParamType.CUSTOMIZE_TYPE.getType());
        duplicate.setParamName("source_region");
        duplicate.setParamCommand("old-value");
        List<ScheduleTaskParamShade> ordinary = new ArrayList<>(Collections.singletonList(duplicate));
        service.prepare(downstream, action, ordinary);
        assertEquals("SELECT 'cn-east-1'", action.get("sqlText"));
        assertTrue(ordinary.isEmpty());

        ScheduleJobChainOutputParam computed = new ScheduleJobChainOutputParam();
        computed.setOutputParamType(ChainParamType.SQL_RESULT);
        computed.setTaskType(upstream.getTaskType());
        computed.setParamValue("[[\"100\",\"9876\"],[\"200\",\"8765\"]]");
        when(outputs.selectOne(any())).thenReturn(computed);
        action.put("sqlText", "SELECT ${source_region}, ${source_region}[1][0], ${source_region}[1]");
        service.prepare(downstream, action, Collections.emptyList());
        assertEquals("SELECT 100, 200, (9876,8765)", action.get("sqlText"));

        when(outputs.update(any(), any())).thenReturn(1);
        service.saveSqlResults("A-001", Collections.singletonMap("region", "SELECT 100, 9876"),
                Collections.singletonMap("region", Collections.singletonList(Arrays.asList("100", "9876"))));
        verify(outputs).update(row.capture(), any());
        assertEquals("[[\"100\",\"9876\"]]", row.getValue().getParamValue());

        service.complete("A-001", TaskStatus.FAILED.getStatus());
        verify(outputs, times(2)).delete(any());
    }

    @Test
    public void testHiveOutputAndDownstreamInput() {
        assertOrcOutputAndDownstreamInput(EScheduleJobType.HIVE_SQL, EScheduleJobType.SPARK_SQL);
    }

    @Test
    public void testSparkOutputAndDownstreamInput() {
        assertOrcOutputAndDownstreamInput(EScheduleJobType.SPARK_SQL, EScheduleJobType.HIVE_SQL);
    }

    private void assertOrcOutputAndDownstreamInput(EScheduleJobType upstreamType, EScheduleJobType downstreamType) {
        ScheduleTaskChainParamMapper definitions = mock(ScheduleTaskChainParamMapper.class);
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleJobJobMapper dependencies = mock(ScheduleJobJobMapper.class);
        ScheduleJobMapper jobs = mock(ScheduleJobMapper.class);
        HiveChainParamService hive = mock(HiveChainParamService.class);
        ScheduleChainParamService service = new ScheduleChainParamService(definitions, outputs, dependencies, jobs, hive);

        ScheduleJob upstream = new ScheduleJob();
        upstream.setJobId("hive-001");
        upstream.setTaskId(101L);
        upstream.setTenantId(1L);
        upstream.setTaskType(upstreamType.getType());
        ScheduleTaskChainParam output = new ScheduleTaskChainParam();
        output.setType(ChainParamType.OUTPUT);
        output.setOutputParamType(ChainParamType.SQL_RESULT);
        output.setParamName("stats");
        output.setParamCommand("SELECT 100, 9876");
        String path = "hdfs://cluster/data/job/1/output_stats";
        when(hive.outputPath(upstream, "stats")).thenReturn(path);
        when(hive.exportSql(upstream, output.getParamCommand(), path)).thenCallRealMethod();
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(output));
        Map<String, Object> action = new HashMap<>();
        action.put("sqlText", "SELECT 1");
        service.prepare(upstream, action, Collections.emptyList());

        ArgumentCaptor<ScheduleJobChainOutputParam> row = ArgumentCaptor.forClass(ScheduleJobChainOutputParam.class);
        verify(outputs).insert(row.capture());
        assertEquals(path, row.getValue().getParamValue());
        assertNull(row.getValue().getParsedParamCommand());
        String submitted = (String) action.get("sqlText");
        assertTrue(submitted.startsWith("SELECT 1"));
        if (upstreamType == EScheduleJobType.HIVE_SQL) {
            assertTrue(submitted.contains("INSERT OVERWRITE DIRECTORY '" + path + "' STORED AS ORC " + output.getParamCommand()));
        } else {
            assertTrue(submitted.contains("OUTPUT DIRECTORY '" + path + "' STORED AS ORC SELECT 100, 9876"));
        }

        when(outputs.selectList(any())).thenReturn(Collections.singletonList(row.getValue()));
        service.validateOrcOutputs(upstream.getJobId(), 1L);
        verify(hive).validate(1L, Collections.singletonList(path));

        ScheduleJob downstream = new ScheduleJob();
        downstream.setJobId("downstream-001");
        downstream.setTaskId(102L);
        downstream.setTaskType(downstreamType.getType());
        downstream.setTenantId(1L);
        ScheduleTaskChainParam input = new ScheduleTaskChainParam();
        input.setType(ChainParamType.INPUT);
        input.setParamName("upstream_stats");
        input.setFatherTaskId(101L);
        input.setFatherParamName("stats");
        ScheduleJobJob dependency = new ScheduleJobJob();
        dependency.setParentJobKey("hive-key");
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(input));
        when(dependencies.selectList(any())).thenReturn(Collections.singletonList(dependency));
        when(jobs.selectOne(any())).thenReturn(upstream);
        when(outputs.selectOne(any())).thenReturn(row.getValue());
        when(hive.read(1L, path, 0, 1)).thenReturn("9876");
        action.put("sqlText", "SELECT ${upstream_stats}[0][1]");
        service.prepare(downstream, action, Collections.emptyList());
        assertEquals("SELECT 9876", action.get("sqlText"));

        service.complete(upstream.getJobId(), TaskStatus.FAILED.getStatus());
        verify(hive).clean(1L, Collections.singletonList(path));
    }

    @Test
    public void testTaskTypeWhitelist() {
        ScheduleTaskChainParam input = new ScheduleTaskChainParam();
        input.setType(ChainParamType.INPUT);
        input.setParamName("source");
        ChainParamSupport.validate(EScheduleJobType.SYNC.getType(), input);
        assertRejected(() -> ChainParamSupport.validate(EScheduleJobType.DATAX.getType(), input), "不支持链路输入");

        ScheduleTaskChainParam output = new ScheduleTaskChainParam();
        output.setType(ChainParamType.OUTPUT);
        output.setParamName("stats");
        output.setOutputParamType(ChainParamType.CONSTANT);
        ChainParamSupport.validate(EScheduleJobType.SPARK_SQL.getType(), output);
        assertRejected(() -> ChainParamSupport.validate(EScheduleJobType.SYNC.getType(), output), "不支持链路输出");
        assertRejected(() -> ChainParamSupport.validate(EScheduleJobType.CLICK_HOUSE_SQL.getType(), output), "不支持链路输出");

        output.setOutputParamType(ChainParamType.SQL_RESULT);
        ChainParamSupport.validate(EScheduleJobType.HIVE_SQL.getType(), output);
        ChainParamSupport.validate(EScheduleJobType.MYSQL.getType(), output);
        ChainParamSupport.validate(EScheduleJobType.SPARK_SQL.getType(), output);
        ChainParamSupport.validate(EScheduleJobType.SHELL.getType(), output);
        ChainParamSupport.validate(EScheduleJobType.PYTHON.getType(), output);
        ChainParamSupport.validateDorisDatasource(DataSourceType.DORIS.getVal());
        assertRejected(() -> ChainParamSupport.validateDorisDatasource(DataSourceType.DorisRestful.getVal()), "仅支持 JDBC");
    }

    @Test
    public void testScriptOutputAndDownstreamInput() throws Exception {
        ScheduleTaskChainParamMapper definitions = mock(ScheduleTaskChainParamMapper.class);
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleJobJobMapper dependencies = mock(ScheduleJobJobMapper.class);
        ScheduleJobMapper jobs = mock(ScheduleJobMapper.class);
        HiveChainParamService files = mock(HiveChainParamService.class);
        ScheduleChainParamService service = new ScheduleChainParamService(definitions, outputs, dependencies, jobs, files);

        ScheduleJob upstream = new ScheduleJob();
        upstream.setJobId("shell-001");
        upstream.setTaskId(101L);
        upstream.setTaskType(EScheduleJobType.SHELL.getType());
        ScheduleTaskChainParam definition = new ScheduleTaskChainParam();
        definition.setType(ChainParamType.OUTPUT);
        definition.setOutputParamType(ChainParamType.SQL_RESULT);
        definition.setParamName("value");
        definition.setParamCommand("echo 9876");
        String path = "hdfs://cluster/data/job/1/output_value";
        when(files.outputPath(upstream, "value")).thenReturn(path);
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(definition));
        service.prepare(upstream, new HashMap<>(), Collections.emptyList());
        ArgumentCaptor<ScheduleJobChainOutputParam> output = ArgumentCaptor.forClass(ScheduleJobChainOutputParam.class);
        verify(outputs).insert(output.capture());
        ScheduleJobChainOutputParam row = output.getValue();
        assertEquals(path, row.getParamValue());

        assertTrue(ScriptService.appendOutputs("echo main", upstream.getTaskType(), null,
                Collections.singletonList(row), Collections.emptyList(), null).contains("echo 9876\n} > 'output_value'"));
        row.setParamCommand("print(9876)");
        String python = ScriptService.appendOutputs("print('main')", EScheduleJobType.PYTHON.getType(), "/tmp/script",
                Collections.singletonList(row), Collections.emptyList(), null);
        assertTrue(python.contains("open(\"/tmp/script/output_value\", 'w')"));
        assertTrue(python.contains("        print(9876)\n    finally:"));

        when(outputs.selectList(any())).thenReturn(Collections.singletonList(row));
        service.validateScriptOutputs("shell-001", 1L, "{\"chainOutputDir\":\"/tmp/script\"}");
        verify(files).uploadScriptFiles(1L, "/tmp/script", Collections.singletonList(path));
        verify(files).validate(1L, Collections.singletonList(path));

        ScheduleTaskChainParam input = new ScheduleTaskChainParam();
        input.setType(ChainParamType.INPUT);
        input.setParamName("source_value");
        input.setFatherTaskId(101L);
        input.setFatherParamName("value");
        ScheduleJobJob edge = new ScheduleJobJob();
        edge.setParentJobKey("shell-key");
        when(definitions.selectList(any())).thenReturn(Collections.singletonList(input));
        when(dependencies.selectList(any())).thenReturn(Collections.singletonList(edge));
        when(jobs.selectOne(any())).thenReturn(upstream);
        when(outputs.selectOne(any())).thenReturn(row);
        when(files.readScript(1L, path)).thenReturn("9876");
        ScheduleJob downstream = new ScheduleJob();
        downstream.setJobId("downstream-001");
        downstream.setTaskId(102L);
        downstream.setTenantId(1L);
        downstream.setTaskType(EScheduleJobType.SPARK_SQL.getType());
        Map<String, Object> action = new HashMap<>();
        action.put("sqlText", "SELECT ${source_value}");
        service.prepare(downstream, action, Collections.emptyList());
        assertEquals("SELECT 9876", action.get("sqlText"));
        action.put("sqlText", "SELECT ${source_value}[0]");
        assertRejected(() -> service.prepare(downstream, action, Collections.emptyList()), "不支持下标");
    }

    private void assertRejected(Runnable action, String message) {
        try {
            action.run();
            fail("预期链路参数配置校验失败");
        } catch (TaierDefineException e) {
            assertTrue(e.getMessage().contains(message));
        }
    }

    @Test
    public void testTemporaryJobUsesSuccessfulParentAndKeepsPreviousOutputUntilSuccess() {
        ScheduleTaskChainParamMapper definitions = mock(ScheduleTaskChainParamMapper.class);
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleJobJobMapper dependencies = mock(ScheduleJobJobMapper.class);
        ScheduleJobMapper jobs = mock(ScheduleJobMapper.class);
        HiveChainParamService files = mock(HiveChainParamService.class);
        ScheduleChainParamService service = new ScheduleChainParamService(definitions, outputs, dependencies, jobs, files);
        ScheduleJob job = new ScheduleJob();
        job.setJobId("temp-current");
        job.setTaskId(102L);
        job.setTaskType(EScheduleJobType.MYSQL.getType());
        job.setType(EScheduleType.TEMP_JOB.getType());
        job.setTenantId(1L);

        ScheduleJobChainOutputParam upstream = new ScheduleJobChainOutputParam();
        upstream.setJobId("temp-upstream");
        upstream.setParamValue("9876");
        upstream.setOutputParamType(ChainParamType.CONSTANT);
        when(outputs.findLatestSuccessfulTemporaryOutput(1L, 101L, "value",
                EScheduleType.TEMP_JOB.getType(), TaskStatus.FINISHED.getStatus(), 0)).thenReturn(upstream);

        Map<String, Object> action = new HashMap<>();
        action.put("sqlText", "SELECT ${source}");
        action.put("chainParams", "[{\"type\":5,\"paramName\":\"source\",\"fatherTaskId\":101,\"fatherParamName\":\"value\"},"
                + "{\"type\":6,\"paramName\":\"next\",\"outputParamType\":2,\"paramCommand\":\"ok\"}]");
        ScheduleTaskParamShade duplicate = new ScheduleTaskParamShade();
        duplicate.setType(EParamType.CUSTOMIZE_TYPE.getType());
        duplicate.setParamName("source");
        duplicate.setParamCommand("1");
        List<ScheduleTaskParamShade> ordinary = new ArrayList<>(Collections.singletonList(duplicate));
        service.prepare(job, action, ordinary);

        assertTrue(ordinary.isEmpty());
        assertEquals("SELECT 9876", action.get("sqlText"));
        verify(definitions, never()).selectList(any());
        verify(dependencies, never()).selectList(any());
        verify(outputs).delete(any());
        verify(files, never()).clean(any(), any());
        verify(outputs, never()).listOlderSuccessfulTemporaryOutputs(any(), any(), any(), any(), any(), any());
        ArgumentCaptor<ScheduleJobChainOutputParam> captured = ArgumentCaptor.forClass(ScheduleJobChainOutputParam.class);
        verify(outputs).insert(captured.capture());
        assertEquals(Integer.valueOf(EScheduleType.TEMP_JOB.getType()), captured.getValue().getJobType());
        assertEquals("temp-current", captured.getValue().getJobId());

        when(outputs.findLatestSuccessfulTemporaryOutput(1L, 101L, "value",
                EScheduleType.TEMP_JOB.getType(), TaskStatus.FINISHED.getStatus(), 0)).thenReturn(null);
        action.put("sqlText", "SELECT ${source}");
        action.put("chainParams", "[{\"type\":5,\"paramName\":\"source\",\"fatherTaskId\":101,\"fatherParamName\":\"value\"}]");
        assertRejected(() -> service.prepare(job, action, ordinary), "找不到上游临时输出");
    }

    @Test
    public void testLegacyJobWithNoDefinitionsDoesNotAccessOutputTable() {
        ScheduleTaskChainParamMapper definitions = mock(ScheduleTaskChainParamMapper.class);
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleChainParamService service = new ScheduleChainParamService(definitions, outputs,
                mock(ScheduleJobJobMapper.class), mock(ScheduleJobMapper.class), mock(HiveChainParamService.class));
        when(definitions.selectList(any())).thenReturn(Collections.emptyList());
        ScheduleJob job = new ScheduleJob();
        job.setTaskId(102L);
        job.setType(EScheduleType.NORMAL_SCHEDULE.getType());
        Map<String, Object> action = new HashMap<>();
        action.put("sqlText", "SELECT 1");

        service.prepare(job, action, Collections.emptyList());

        assertEquals("SELECT 1", action.get("sqlText"));
        assertFalse(action.containsKey("chainOutput"));
        verify(outputs, never()).delete(any());
        verify(outputs, never()).selectList(any());
    }

    @Test
    public void testExpiryKeepsRunningOutputs() {
        ScheduleJobChainOutputParamMapper outputs = mock(ScheduleJobChainOutputParamMapper.class);
        ScheduleJobMapper jobs = mock(ScheduleJobMapper.class);
        HiveChainParamService files = mock(HiveChainParamService.class);
        ScheduleChainParamService service = new ScheduleChainParamService(mock(ScheduleTaskChainParamMapper.class),
                outputs, mock(ScheduleJobJobMapper.class), jobs, files);
        ScheduleJobChainOutputParam row = new ScheduleJobChainOutputParam();
        row.setId(9L);
        row.setJobId("temp-job");
        row.setTaskType(EScheduleJobType.HIVE_SQL.getType());
        row.setOutputParamType(ChainParamType.SQL_RESULT);
        row.setParamValue("hdfs://cluster/result");
        ScheduleJob job = new ScheduleJob();
        job.setTenantId(1L);
        job.setStatus(TaskStatus.RUNNING.getStatus());
        when(outputs.selectList(any())).thenReturn(Collections.singletonList(row));
        when(jobs.selectOne(any())).thenReturn(job);
        LocalDateTime cutoff = LocalDateTime.of(2026, 12, 6, 0, 0);
        assertEquals(9L, service.cleanExpiredOutputs(0L, cutoff, true));
        verify(outputs, never()).deleteBatchIds(any());

        job.setStatus(TaskStatus.FINISHED.getStatus());
        assertEquals(9L, service.cleanExpiredOutputs(0L, cutoff, true));
        verify(outputs).deleteBatchIds(Collections.singletonList(9L));
        verify(files).clean(1L, Collections.singletonList("hdfs://cluster/result"));
    }
}
