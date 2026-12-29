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

package com.dtstack.taier.develop.service.develop.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.dtstack.taier.common.enums.Deleted;
import com.dtstack.taier.common.enums.EComponentType;
import com.dtstack.taier.common.exception.DtCenterDefException;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleJobHistory;
import com.dtstack.taier.dao.mapper.ScheduleJobHistoryMapper;
import com.dtstack.taier.dao.mapper.ScheduleJobMapper;
import com.dtstack.taier.datasource.api.downloader.IDownloader;
import com.dtstack.taier.datasource.api.utils.AssertUtils;
import com.dtstack.taier.develop.dto.devlop.DownloadLogVO;
import com.dtstack.taier.develop.utils.develop.hive.service.LogPluginDownload;
import com.dtstack.taier.scheduler.service.ClusterService;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletResponse;
import java.io.BufferedOutputStream;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class FlinkDownloadLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FlinkDownloadLogService.class);

    @Autowired
    private ScheduleJobMapper scheduleJobMapper;

    @Autowired
    private ScheduleJobHistoryMapper scheduleJobHistoryMapper;

    @Autowired
    private ClusterService clusterService;

    /**
     * 根据 UIC 租户 ID 和 yarn 上任务 ID 下载任务日志
     *
     * @param applicationId yarn 任务 ID
     * @param tenantId      UIC 租户 ID
     * @param limitNum      限制大小
     * @param taskManagerId taskManagerId
     * @return 日志下载器
     */
    public LogPluginDownload downloadJobLogWithAppId(String applicationId, Long tenantId, Integer limitNum, String taskManagerId) throws Exception {
        if (StringUtils.isBlank(applicationId)) {
            throw new DtCenterDefException("applicationId 不能为空,可能任务尚未完成或提交失败,请检查运行日志");
        }
        Map yarnConf = clusterService.getComponentByTenantId(tenantId, EComponentType.YARN.getTypeCode(), false,
                Map.class, null);
        Map hadoopConf = clusterService.getComponentByTenantId(tenantId, EComponentType.HDFS.getTypeCode(), false,
                Map.class, null);
        return new LogPluginDownload(applicationId, yarnConf, hadoopConf, null, taskManagerId, limitNum);
    }

    public void writeJobLog(String jobId, Long tenantId, String taskManagerId,
                            HttpServletResponse response) throws Exception {
        writeJobLog(jobId, tenantId, taskManagerId, null, response);
    }

    public void writeJobLog(String jobId, Long tenantId, String taskManagerId,
                            String historyApplicationId, HttpServletResponse response) throws Exception {
        ScheduleJob job = getByJobId(jobId);
        if (job == null || tenantId == null || !Objects.equals(job.getTenantId(), tenantId)) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND, "Flink job not found");
            return;
        }

        // 原有调用读取当前实例。历史下载必须使用所选记录的 Application ID，重跑后两者可能不同。
        String applicationId = job.getApplicationId();
        if (historyApplicationId != null) {
            // YARN 下载器按 Application ID 读取日志，先确认该 ID 确实属于已授权的 Job。
            if (StringUtils.isBlank(historyApplicationId)
                    || scheduleJobHistoryMapper.selectCount(Wrappers.<ScheduleJobHistory>query()
                            .eq("job_id", jobId)
                            .eq("application_id", historyApplicationId)
                            .eq("is_deleted", Deleted.NORMAL.getStatus())) == 0) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND, "Flink job history not found");
                return;
            }
            applicationId = historyApplicationId;
        }

        IDownloader downloader = downloadJobLogWithAppId(applicationId, tenantId,
                Integer.MAX_VALUE, taskManagerId).getHdfsLogDownloader();
        try {
            if (downloader.reachedEnd()) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND, "Flink logs not found");
                return;
            }

            String fileName = StringUtils.isBlank(taskManagerId) ? "flink-job.log" : "taskmanager-container.log";
            response.setContentType("application/octet-stream");
            response.setHeader("Content-Disposition", "attachment; filename=" + fileName);
            response.setHeader("Cache-Control", "no-store");
            try (BufferedOutputStream output = new BufferedOutputStream(response.getOutputStream())) {
                do {
                    Object row = downloader.readNext();
                    if (row != null) {
                        output.write(row.toString().getBytes(StandardCharsets.UTF_8));
                    }
                } while (!downloader.reachedEnd());
            }
        } finally {
            try {
                downloader.close();
            } catch (Exception e) {
                LOGGER.warn("Failed to close the Flink log downloader for job {}", jobId, e);
            }
        }
    }

    /**
     * 返回下载jobLog的downloader
     *
     * @param downloadLogVO
     * @return
     * @throws Exception
     */
    public LogPluginDownload downloadJobLog(DownloadLogVO downloadLogVO) {
        AssertUtils.notBlank(downloadLogVO.getJobId(), "jobId不能为空");
        try {
            ScheduleJob scheduleJob = getByJobId(downloadLogVO.getJobId());
            AssertUtils.notNull(scheduleJob, "job不能为空");
            return downloadJobLogWithAppId(scheduleJob.getApplicationId(), downloadLogVO.getTenantId(), Integer.MAX_VALUE, null);
        } catch (Exception e) {
            LOGGER.error(e.getMessage(), e);
            throw new DtCenterDefException(e.getMessage(), e);
        }
    }

    public ScheduleJob getByJobId(String jobId) {
        List<ScheduleJob> scheduleJobs = scheduleJobMapper.getRdosJobByJobIds(Arrays.asList(jobId));
        if (org.apache.commons.collections.CollectionUtils.isNotEmpty(scheduleJobs)) {
            return scheduleJobs.get(0);
        } else {
            return null;
        }
    }
}
