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

package com.dtstack.taier.develop.service.schedule;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.dtstack.taier.common.enums.Deleted;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.enums.EScheduleStatus;
import com.dtstack.taier.common.exception.DtCenterDefException;
import com.dtstack.taier.common.exception.ErrorCode;
import com.dtstack.taier.dao.domain.ChainParamType;
import com.dtstack.taier.dao.domain.ScheduleTaskChainParam;
import com.dtstack.taier.dao.domain.ScheduleTaskShade;
import com.dtstack.taier.dao.domain.ScheduleTaskShadeInfo;
import com.dtstack.taier.dao.domain.ScheduleTaskTaskShade;
import com.dtstack.taier.dao.domain.User;
import com.dtstack.taier.dao.mapper.ScheduleTaskChainParamMapper;
import com.dtstack.taier.dao.mapper.ScheduleTaskShadeMapper;
import com.dtstack.taier.dao.pager.PageResult;
import com.dtstack.taier.develop.graph.FlatDirectedGraphLoopJudge;
import com.dtstack.taier.develop.graph.GenericFlatFlatDirectedGraphLoopJudge;
import com.dtstack.taier.develop.graph.adapter.ScheduleTaskTaskShadeFlatGraphSideAdapterFlat;
import com.dtstack.taier.develop.mapstruct.task.ScheduleTaskMapstructTransfer;
import com.dtstack.taier.develop.service.datasource.impl.DatasourceService;
import com.dtstack.taier.develop.service.user.UserService;
import com.dtstack.taier.develop.vo.schedule.ReturnScheduleTaskVO;
import com.dtstack.taier.develop.vo.schedule.ReturnTaskSupportTypesVO;
import com.dtstack.taier.pluginapi.enums.ComputeType;
import com.dtstack.taier.scheduler.dto.schedule.QueryTaskListDTO;
import com.dtstack.taier.scheduler.dto.schedule.SavaTaskDTO;
import com.dtstack.taier.scheduler.service.ChainParamSupport;
import com.dtstack.taier.scheduler.service.ScheduleTaskShadeInfoService;
import com.google.common.collect.Lists;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @Auther: dazhi
 * @Date: 2021/12/6 3:48 PM
 * @Email:dazhi@dtstack.com
 * @Description:
 */
@Service
public class TaskService extends ServiceImpl<ScheduleTaskShadeMapper, ScheduleTaskShade> {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskService.class);

    @Autowired
    private UserService userService;

    @Autowired
    private TaskTaskService tasktaskService;

    @Autowired
    private ScheduleTaskShadeInfoService scheduleTaskShadeInfoService;

    @Autowired
    private ScheduleTaskChainParamMapper chainParamMapper;

    @Autowired
    private DatasourceService datasourceService;

    /**
     * 根据任务id获得任务
     *
     * @param taskId 任务id
     * @return 任务
     */
    public ScheduleTaskShade findTaskByTaskId(Long taskId){
        return taskId != null ? this.lambdaQuery()
                .eq(ScheduleTaskShade::getTaskId, taskId)
                .eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                .one() : null;
    }

    public List<ScheduleTaskShade> findTaskByTaskIds(List<Long> taskIds) {
        if(CollectionUtils.isEmpty(taskIds)){
            return new ArrayList<>();
        }
        return this.lambdaQuery()
                .in(ScheduleTaskShade::getTaskId, taskIds)
                .eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus()).list();
    }

    /**
     * 删除任务
     */
    public Boolean deleteTask(Long taskId, Long modifyUserId) {
        if (taskId == null) {
            return Boolean.FALSE;
        }

        // 逻辑删除任务
        ScheduleTaskShade scheduleTaskShade = new ScheduleTaskShade();
        scheduleTaskShade.setIsDeleted(Deleted.DELETED.getStatus());
        scheduleTaskShade.setModifyUserId(modifyUserId);
        this.lambdaUpdate().eq(ScheduleTaskShade::getTaskId, taskId).update(scheduleTaskShade);

        // 直接删除任务依赖
        return tasktaskService.lambdaUpdate().eq(ScheduleTaskTaskShade::getTaskId, taskId).remove();
    }

    /**
     * 获得任务被依赖的任务
     *
     * @param taskId 任务id
     * @return
     */
    public List<ScheduleTaskShade> listRelyCurrentTask(Long taskId) {
        List<ScheduleTaskTaskShade> scheduleTaskTaskShadeList = tasktaskService.lambdaQuery()
                .eq(ScheduleTaskTaskShade::getParentTaskId, taskId)
                .eq(ScheduleTaskTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                .list();

        if (CollectionUtils.isEmpty(scheduleTaskTaskShadeList)) {
            return Lists.newArrayList();
        }

        List<Long> childTaskIdList = scheduleTaskTaskShadeList.stream().map(ScheduleTaskTaskShade::getTaskId).collect(Collectors.toList());
        return this.lambdaQuery().in(ScheduleTaskShade::getTaskId,childTaskIdList).eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus()).list();
    }

    /**
     * 提交单个任务 (不包括工作流)
     * @param savaTaskDTO 任务
     * @return 是否提交成功
     */
    @Transactional(rollbackFor = Exception.class)
    public Boolean saveTask(SavaTaskDTO savaTaskDTO) {
        ScheduleTaskShade scheduleTaskShade = savaTaskDTO.getScheduleTaskShade();
        validateChainParams(scheduleTaskShade, savaTaskDTO.getChainParams());

        ScheduleTaskShade dbTaskShade = this.lambdaQuery()
                .eq(ScheduleTaskShade::getTaskId, scheduleTaskShade.getTaskId())
                .eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                .one();

        List<ScheduleTaskChainParam> chainParams = savaTaskDTO.getChainParams();
        boolean saveChainParams = CollectionUtils.isNotEmpty(chainParams);
        if (!saveChainParams && chainParams != null && dbTaskShade != null) {
            JSONObject previous = scheduleTaskShadeInfoService.getInfoJSON(scheduleTaskShade.getTaskId());
            saveChainParams = previous != null && CollectionUtils.isNotEmpty(
                    JSON.parseArray(previous.getString("chainParams")));
        }

        ScheduleTaskShadeInfo scheduleTaskShadeInfo = new ScheduleTaskShadeInfo();
        scheduleTaskShadeInfo.setInfo(scheduleTaskShade.getExtraInfo());
        scheduleTaskShadeInfo.setTaskId(scheduleTaskShade.getTaskId());
        // 保存任务或者更新任务
        if (dbTaskShade != null) {
            scheduleTaskShade.setId(dbTaskShade.getId());
            this.updateById(scheduleTaskShade);
            scheduleTaskShadeInfoService.update(scheduleTaskShadeInfo,scheduleTaskShade.getTaskId());
        } else {
            this.save(scheduleTaskShade);
            scheduleTaskShadeInfoService.insert(scheduleTaskShadeInfo);
        }


        // 保存关系
        List<Long> parentTaskIdList = savaTaskDTO.getParentTaskIdList();

        List<ScheduleTaskTaskShade> scheduleTaskTaskShadeList = Lists.newArrayList();
        for (Long parentTaskId : parentTaskIdList) {
            ScheduleTaskTaskShade scheduleTaskTaskShade = new ScheduleTaskTaskShade();

            scheduleTaskTaskShade.setTenantId(scheduleTaskShade.getTenantId());
            scheduleTaskTaskShade.setTaskId(scheduleTaskShade.getTaskId());
            scheduleTaskTaskShade.setParentTaskId(parentTaskId);
            scheduleTaskTaskShadeList.add(scheduleTaskTaskShade);
        }
        // 成环判断
        if (checkLoop(scheduleTaskTaskShadeList)) {
            throw new DtCenterDefException(ErrorCode.TASK_DEPENDENCY_IS_LOOP);
        }
        // 删除任务依赖
        tasktaskService.lambdaUpdate().eq(ScheduleTaskTaskShade::getTaskId, scheduleTaskShade.getTaskId()).remove();
        boolean saved = tasktaskService.saveBatch(scheduleTaskTaskShadeList);
        if (saveChainParams) {
            saveChainParams(scheduleTaskShade, chainParams);
        }
        return saved;
    }

    private void validateChainParams(ScheduleTaskShade task, List<ScheduleTaskChainParam> params) {
        if (CollectionUtils.isEmpty(params)) {
            return;
        }
        params.forEach(param -> ChainParamSupport.validate(task.getTaskType(), param));
        if (EScheduleJobType.DORIS_SQL.getType().equals(task.getTaskType()) && params.stream()
                .anyMatch(param -> Integer.valueOf(ChainParamType.OUTPUT).equals(param.getType())
                        && Integer.valueOf(ChainParamType.SQL_RESULT).equals(param.getOutputParamType()))) {
            Integer sourceType = task.getDatasourceId() == null ? null
                    : datasourceService.getOne(task.getDatasourceId()).getType();
            ChainParamSupport.validateDorisDatasource(sourceType);
        }
    }

    private void saveChainParams(ScheduleTaskShade task, List<ScheduleTaskChainParam> params) {
        chainParamMapper.delete(Wrappers.lambdaQuery(ScheduleTaskChainParam.class)
                .eq(ScheduleTaskChainParam::getTaskId, task.getTaskId()));
        for (ScheduleTaskChainParam param : params) {
            param.setId(null);
            param.setTaskId(task.getTaskId());
            param.setTaskType(task.getTaskType());
            param.setFlowId(task.getFlowId());
            param.setGmtCreate(null);
            param.setGmtModified(null);
            if (Integer.valueOf(ChainParamType.INPUT).equals(param.getType())) {
                param.setOutputParamType(null);
                param.setParamCommand(null);
            } else {
                param.setFatherTaskId(null);
                param.setFatherParamName(null);
            }
            chainParamMapper.insert(param);
        }
    }

    private boolean checkLoop(List<ScheduleTaskTaskShade> scheduleTaskTaskShadeList) {
        if (CollectionUtils.isEmpty(scheduleTaskTaskShadeList)) {
            return false;
        }
        Function<List<Long>, List<ScheduleTaskTaskShadeFlatGraphSideAdapterFlat>> parentProvider = taskIds -> {
            List<ScheduleTaskTaskShade> parentScheduleTaskTaskShadeList = tasktaskService.lambdaQuery()
                    .in(ScheduleTaskTaskShade::getTaskId, taskIds)
                    .eq(ScheduleTaskTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                    .list();
            return ScheduleTaskTaskShadeFlatGraphSideAdapterFlat.build(parentScheduleTaskTaskShadeList);
        };

        Function<List<Long>, List<ScheduleTaskTaskShadeFlatGraphSideAdapterFlat>> childProvider = parentIds -> {
            List<ScheduleTaskTaskShade> scheduleTaskTaskShadeList1 = tasktaskService.lambdaQuery()
                    .in(ScheduleTaskTaskShade::getParentTaskId, parentIds)
                    .eq(ScheduleTaskTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                    .list();
            return ScheduleTaskTaskShadeFlatGraphSideAdapterFlat.build(scheduleTaskTaskShadeList1);
        };

        List<ScheduleTaskTaskShadeFlatGraphSideAdapterFlat> adapters = ScheduleTaskTaskShadeFlatGraphSideAdapterFlat.build(scheduleTaskTaskShadeList);

        FlatDirectedGraphLoopJudge<Long, Long, ScheduleTaskTaskShadeFlatGraphSideAdapterFlat> loopJudge
                = new GenericFlatFlatDirectedGraphLoopJudge<>(adapters);

        return loopJudge.isLoop(parentProvider, childProvider);
    }

    /**
     * 查询任务列表
     *
     * @param dto 查询条件
     * @return
     */
    public PageResult<List<ReturnScheduleTaskVO>> queryTasks(QueryTaskListDTO dto) {
        Page<ScheduleTaskShade> page = new Page<>(dto.getCurrentPage(), dto.getPageSize());
        // 分页查询
        Page<ScheduleTaskShade> resultPage = this.lambdaQuery()
                .eq(ScheduleTaskShade::getFlowId,0L)
                .eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                .like(StringUtils.isNotBlank(dto.getName()), ScheduleTaskShade::getName, dto.getName())
                .eq(dto.getOperatorId() != null, ScheduleTaskShade::getCreateUserId, dto.getOperatorId())
                .eq(ScheduleTaskShade::getComputeType, ComputeType.BATCH.getType())
                .eq(dto.getTenantId() != null, ScheduleTaskShade::getTenantId, dto.getTenantId())
                .eq(dto.getScheduleStatus() != null, ScheduleTaskShade::getScheduleStatus, dto.getScheduleStatus())
                .between(dto.getStartModifiedTime() != null && dto.getEndModifiedTime() != null, ScheduleTaskShade::getGmtModified,
                        null == dto.getStartModifiedTime() ? null : new Timestamp(dto.getStartModifiedTime()),
                        null == dto.getEndModifiedTime() ? null : new Timestamp(dto.getEndModifiedTime()))
                .in(CollectionUtils.isNotEmpty(dto.getTaskTypeList()), ScheduleTaskShade::getTaskType, dto.getTaskTypeList())
                .in(CollectionUtils.isNotEmpty(dto.getPeriodTypeList()), ScheduleTaskShade::getPeriodType, dto.getPeriodTypeList())
                .page(page);

        List<ReturnScheduleTaskVO> scheduleTaskVOS = ScheduleTaskMapstructTransfer.INSTANCE.beanToTaskVO(resultPage.getRecords());
        List<Long> userIds = resultPage.getRecords().stream().map(ScheduleTaskShade::getCreateUserId).collect(Collectors.toList());
        Map<Long, User> userMap = userService.getUserMap(userIds);
        scheduleTaskVOS.forEach(vo -> vo.setOperatorName(userMap.get(vo.getOperatorId()) != null ? userMap.get(vo.getOperatorId()).getUserName() : ""));
        return new PageResult<>(dto.getCurrentPage(), dto.getPageSize(), resultPage.getTotal(), (int) resultPage.getPages(), scheduleTaskVOS);
    }

    /**
     * 修改任务运行状态
     *
     * @param taskIdList 任务id
     * @param scheduleStatus 调度状态
     * @return 是否更新成功
     */
    public Boolean frozenTask(List<Long> taskIdList, Integer scheduleStatus) {
        if (CollectionUtils.isEmpty(taskIdList)) {
            LOGGER.error("taskIdList is null");
            return Boolean.FALSE;
        }

        if (EScheduleStatus.getStatus(scheduleStatus) == null) {
            LOGGER.error("scheduleStatus is null");
            return Boolean.FALSE;
        }

        ScheduleTaskShade scheduleTask = new ScheduleTaskShade();
        scheduleTask.setScheduleStatus(scheduleStatus);
        return this.lambdaUpdate()
                .in(ScheduleTaskShade::getTaskId,taskIdList)
                .eq(ScheduleTaskShade::getIsDeleted, Deleted.NORMAL.getStatus())
                .update(scheduleTask);
    }

    /**
     * 通过任务名称和所属idc哈希任务
     *
     * @param taskName 任务名称
     * @param ownerId 所属用户id
     * @return taskIds
     */
    public List<ScheduleTaskShade> findTaskByTaskName(String taskName, Long tenantId, Long ownerId) {
        if (StringUtils.isBlank(taskName) && ownerId == null) {
            return Lists.newArrayList();
        }
        return this.lambdaQuery()
                .like(StringUtils.isNotBlank(taskName), ScheduleTaskShade::getName, taskName)
                .eq(ownerId != null, ScheduleTaskShade::getCreateUserId, ownerId)
                .eq(tenantId != null, ScheduleTaskShade::getTenantId, tenantId)
                .list();
    }

    /**
     * 查询工作有下的所有任务
     *
     * @param taskIds 任务i
     * @return 工作流子任务
     */
    public List<ScheduleTaskShade> findAllFlowTasks(List<Long> taskIds) {
        if (CollectionUtils.isEmpty(taskIds)) {
            return Lists.newArrayList();
        }
        return this.lambdaQuery()
                .eq(ScheduleTaskShade::getIsDeleted,Deleted.NORMAL.getStatus())
                .in(ScheduleTaskShade::getFlowId,taskIds)
                .list();
    }

    /**
     * 获得所有任务类型
     *
     * @return 任务类型
     */
    public List<ReturnTaskSupportTypesVO> querySupportJobTypes() {
        List<ReturnTaskSupportTypesVO> returnTaskSupportTypesVOS = Lists.newArrayList();
        EScheduleJobType[] eScheduleJobTypes = EScheduleJobType.values();

        for (EScheduleJobType eScheduleJobType : eScheduleJobTypes) {
            ReturnTaskSupportTypesVO vo = new ReturnTaskSupportTypesVO();
            vo.setTaskTypeName(eScheduleJobType.getName());
            vo.setTaskTypeCode(eScheduleJobType.getType());
            returnTaskSupportTypesVOS.add(vo);
        }
        return returnTaskSupportTypesVOS;
    }
}
