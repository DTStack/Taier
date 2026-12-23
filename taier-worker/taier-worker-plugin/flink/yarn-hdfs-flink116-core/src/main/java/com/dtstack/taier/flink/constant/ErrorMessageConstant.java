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

package com.dtstack.taier.flink.constant;

/**
 * 插件对外提示语常量，集中管理以便前端统一识别并给出可读文案
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 **/
public class ErrorMessageConstant {

    /** session 不健康且正在重启时的提示，此时提交应被拒绝而非直接失败 */
    public static String WAIT_SESSION_RECOVER = "Flink session cluster is unhealthy, waiting to reboot cluster.";

    /** 日志获取失败（重试恢复类异常）时的提示 */
    public final static String FLINK_GET_LOG_ERROR_UNDO_RESTART_EXCEPTION = "Failed to get the task log";

    /** 无法从 Application Client 获取集群状态时的提示 */
    public final static String FLINK_UNALE_TO_GET_CLUSTERCLIENT_STATUS_EXCEPTION = "Unable to get ClusterClient status from Application Client";

}
