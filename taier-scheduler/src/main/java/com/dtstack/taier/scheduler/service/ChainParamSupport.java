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

import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.dao.domain.ChainParamType;
import com.dtstack.taier.dao.domain.ScheduleTaskChainParam;
import com.dtstack.taier.datasource.api.source.DataSourceType;
import com.google.common.collect.ImmutableSet;

import java.util.Set;

/** 定义支持上下游参数的任务类型及其输出方式。 */
public final class ChainParamSupport {

    private static final Set<Integer> RDB_TYPES = ImmutableSet.of(
            EScheduleJobType.MYSQL.getType(),
            EScheduleJobType.ORACLE_SQL.getType(),
            EScheduleJobType.SQLSERVER.getType(),
            EScheduleJobType.TIDB.getType(),
            EScheduleJobType.GREENPLUM.getType(),
            EScheduleJobType.GAUSS_DB.getType(),
            EScheduleJobType.OCEANBASE_SQL.getType(),
            EScheduleJobType.DORIS_SQL.getType(),
            EScheduleJobType.TRINO_SQL.getType(),
            EScheduleJobType.PRESTO_SQL.getType());

    private static final Set<Integer> OUTPUT_TYPES = ImmutableSet.<Integer>builder()
            .addAll(RDB_TYPES)
            .add(EScheduleJobType.HIVE_SQL.getType(), EScheduleJobType.SPARK_SQL.getType(),
                    EScheduleJobType.SHELL.getType(), EScheduleJobType.PYTHON.getType())
            .build();

    private ChainParamSupport() {
    }

    public static boolean isRdb(Integer taskType) {
        return RDB_TYPES.contains(taskType);
    }

    public static boolean supportsOutput(Integer taskType) {
        return OUTPUT_TYPES.contains(taskType);
    }

    public static void validate(Integer taskType, ScheduleTaskChainParam definition) {
        boolean input = Integer.valueOf(ChainParamType.INPUT).equals(definition.getType());
        boolean output = Integer.valueOf(ChainParamType.OUTPUT).equals(definition.getType());
        boolean bothDirections = OUTPUT_TYPES.contains(taskType);
        boolean supported = input ? bothDirections || EScheduleJobType.SYNC.getType().equals(taskType)
                : output && bothDirections;
        if (!supported) {
            String kind = input ? "输入" : "输出";
            throw new TaierDefineException("当前任务类型不支持链路" + kind + "参数，任务类型："
                    + taskType + "，参数：" + definition.getParamName());
        }
        if (output && Integer.valueOf(ChainParamType.SQL_RESULT).equals(definition.getOutputParamType())
                && !isRdb(taskType) && !writesOrc(taskType) && !writesScriptText(taskType)) {
            throw new TaierDefineException("当前任务类型尚未接入计算型输出，任务类型："
                    + taskType + "，参数：" + definition.getParamName());
        }
    }

    public static void validateDorisDatasource(Integer datasourceType) {
        if (!Integer.valueOf(DataSourceType.DORIS.getVal()).equals(datasourceType)) {
            throw new TaierDefineException("Doris 计算型输出参数仅支持 JDBC 数据源");
        }
    }

    public static boolean writesOrc(Integer taskType) {
        return EScheduleJobType.HIVE_SQL.getType().equals(taskType)
                || EScheduleJobType.SPARK_SQL.getType().equals(taskType);
    }

    public static boolean writesScriptText(Integer taskType) {
        return EScheduleJobType.SHELL.getType().equals(taskType)
                || EScheduleJobType.PYTHON.getType().equals(taskType);
    }
}
