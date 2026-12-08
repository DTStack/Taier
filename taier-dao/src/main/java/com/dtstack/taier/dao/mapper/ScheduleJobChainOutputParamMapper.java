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

package com.dtstack.taier.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.dtstack.taier.dao.domain.ScheduleJobChainOutputParam;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface ScheduleJobChainOutputParamMapper extends BaseMapper<ScheduleJobChainOutputParam> {

    @Select("SELECT o.* FROM schedule_job_chain_output_param o JOIN schedule_job j ON j.job_id = o.job_id "
            + "WHERE j.tenant_id = #{tenantId} AND j.task_id = #{taskId} AND j.type = #{jobType} "
            + "AND j.status = #{status} AND j.is_deleted = #{deleted} "
            + "AND o.task_id = #{taskId} AND o.job_type = #{jobType} AND o.param_name = #{paramName} "
            + "AND o.param_value IS NOT NULL ORDER BY j.id DESC, o.id DESC LIMIT 1")
    ScheduleJobChainOutputParam findLatestSuccessfulTemporaryOutput(@Param("tenantId") Long tenantId,
            @Param("taskId") Long taskId, @Param("paramName") String paramName, @Param("jobType") Integer jobType,
            @Param("status") Integer status, @Param("deleted") Integer deleted);

    @Select("SELECT o.* FROM schedule_job_chain_output_param o JOIN schedule_job j ON j.job_id = o.job_id "
            + "WHERE j.tenant_id = #{tenantId} AND j.task_id = #{taskId} AND j.id < #{jobId} "
            + "AND j.type = #{jobType} AND j.status = #{status} AND j.is_deleted = #{deleted} "
            + "AND o.task_id = #{taskId} AND o.job_type = #{jobType}")
    List<ScheduleJobChainOutputParam> listOlderSuccessfulTemporaryOutputs(@Param("tenantId") Long tenantId,
            @Param("taskId") Long taskId, @Param("jobId") Long jobId, @Param("jobType") Integer jobType,
            @Param("status") Integer status, @Param("deleted") Integer deleted);
}
