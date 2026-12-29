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

package com.dtstack.taier.flink.util;

import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.base.util.HttpClientUtil;
import com.dtstack.taier.base.util.KerberosUtils;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import com.dtstack.taier.flink.config.FlinkConfig;
import com.dtstack.taier.flink.constant.ConfigConstant;
import com.google.common.collect.Lists;
import org.apache.commons.lang3.StringUtils;
import org.apache.hadoop.conf.Configuration;
import org.apache.http.Header;
import org.apache.http.message.BasicHeader;
import org.jsoup.Jsoup;
import org.jsoup.select.Elements;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析 Yarn REST（/ws/v1/cluster/apps/{appId}）返回的应用信息与容器日志页面，
 * 提取日志访问地址与字节数，供前端做日志滚动下载
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */

public class ApplicationWSParser {
    /** 应用信息在返回 json 中的根节点名 */
    public static final String AM_ROOT_TAG = "app";
    public static final String AM_STATUE = "state";
    /** JobManager 容器日志入口地址，TaskManager 的日志地址由它推导 */
    public static final String AM_CONTAINER_LOGS_TAG = "amContainerLogs";
    public static final String AM_USER_TAG = "user";
    /** 应用代理地址，用于查询 taskmanagers 列表 */
    public static final String TRACKING_URL = "trackingUrl";

    /** 从日志页面链接文本中解析文件名与字节数，如 "stdout: 1,234 bytes" */
    private static final Pattern ERR_INFO_BYTE_PATTERN = Pattern.compile("(?<name>[^:]+):+\\s+[a-zA-Z\\s]+(\\d+)\\s*bytes");
    /** 只采集常见日志文件，过滤掉归档等无关链接 */
    private static final String LOG_FILE_REGEX = "[a-zA-Z]+\\.(log|err|out)";

    /** 应用信息的扁平化结果，避免上层反复按层级取值 */
    public final Map<String, String> amParams;

    public ApplicationWSParser(String jsonStr) {
        JSONObject jsonObject = JSONObject.parseObject(jsonStr);
        JSONObject rootEle = jsonObject.getJSONObject(AM_ROOT_TAG);
        this.amParams = rootEle.toJavaObject(Map.class);
    }

    public String getParamContent(String key) {
        return amParams.get(key);
    }


    /** 解析单个容器（JobManager 或某个 TaskManager）日志页，产出日志文件清单 */
    public RollingBaseInfo parseContainerLogBaseInfo(FlinkConfig base, String containerLogsURL, String preURL, String componen, Configuration yarnConfig) throws Exception {
        // 容器日志页是一个 html 目录页，需要解析出其中每个日志文件的链接与大小
        String amContainerPreViewHttp = ApplicationWSParser.getDataFromYarnRest(base, yarnConfig, containerLogsURL);
        org.jsoup.nodes.Document document = Jsoup.parse(amContainerPreViewHttp);
        Elements el = document.getElementsByClass("content");
        if (el.size() < 1) {
            throw new RuntimeException("httpText don't have any ele in http class : content");
        }

        Elements afs = el.get(0).select("a[href]");
        if (afs.size() < 1) {
            throw new RuntimeException("httpText data format not correct, please check task status or url response content!!");
        }

        RollingBaseInfo rollingBaseInfo = new RollingBaseInfo();
        rollingBaseInfo.setTypeName(componen);

        for (org.jsoup.nodes.Element af : afs) {
            String logURL = af.attr("href");
            //截取url参数部分
            // 去掉 query 参数（如 ?start=0），再补全主机前缀，得到可稳定下载的地址
            logURL = logURL.substring(0, logURL.indexOf("?"));
            logURL = preURL + logURL;

            String jobErrByteStr = af.text();

            String infoTotalBytes = "0";
            String logName = "";

            // 链接文本形如 "stdout: 1,234 bytes"，从中解析文件名与字节数
            Matcher matcher = ERR_INFO_BYTE_PATTERN.matcher(jobErrByteStr);
            if (matcher.find()) {
                logName = StringUtils.trimToEmpty(matcher.group(1));

                infoTotalBytes = matcher.group(2);
            }

            // 只保留 .log/.err/.out 这三类日志，过滤掉其他无关链接
            if (logName.matches(LOG_FILE_REGEX)) {
                rollingBaseInfo.addLogBaseInfo(new LogBaseInfo(logName, logURL, infoTotalBytes));
            }
        }
        return rollingBaseInfo;
    }

    /** 单个日志文件的位置与大小，前端据此分片下载 */
    public class LogBaseInfo {
        String name;
        String url;
        String totalBytes;

        public LogBaseInfo() {

        }

        public LogBaseInfo(String name, String url, String totalBytes) {
            this.name = name;
            this.url = url;
            this.totalBytes = totalBytes;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getTotalBytes() {
            return totalBytes;
        }

        public void setTotalBytes(String totalBytes) {
            this.totalBytes = totalBytes;
        }

        @Override
        public String toString() {
            return "LogBaseInfo{" +
                    "name='" + name + '\'' +
                    ", url='" + url + '\'' +
                    ", totalBytes=" + totalBytes +
                    '}';
        }
    }

    /** 一个容器组件的日志集合，typeName 区分 jobmanager/taskmanager */
    public class RollingBaseInfo {
        String typeName;
        List<LogBaseInfo> logs = Lists.newArrayList();
        /** 附加信息（如 TaskManager 的宿主信息），原样透传给前端 */
        String otherInfo;

        public RollingBaseInfo() {

        }

        public RollingBaseInfo(String typeName, List<LogBaseInfo> logs) {
            this.typeName = typeName;
            this.logs = logs;
        }

        public void addLogBaseInfo(LogBaseInfo logBaseInfo) {
            this.logs.add(logBaseInfo);
        }

        public String getTypeName() {
            return typeName;
        }

        public void setTypeName(String typeName) {
            this.typeName = typeName;
        }

        public List<LogBaseInfo> getLogs() {
            return logs;
        }

        public void setLogs(List<LogBaseInfo> logs) {
            this.logs = logs;
        }

        public String getOtherInfo() {
            return otherInfo;
        }

        public void setOtherInfo(String otherInfo) {
            this.otherInfo = otherInfo;
        }
    }

    /** 访问 Yarn REST，配置了 token 时带上 Bearer 认证头，整个请求在 Kerberos 上下文中执行 */
    public static String getDataFromYarnRest(FlinkConfig flinkConfig, Configuration yarnConfig, String url) throws Exception {
        return KerberosUtils.login(flinkConfig, () -> {
            String token = yarnConfig.get(ConfigConstant.HTTP_AUTHENTICATION_TOKEN_KEY);
            Header[] headers = {};
            if (StringUtils.isNotEmpty(token)) {
                String authKey = "Authorization";
                String authValue = String.format("Bearer %s", token);
                headers = new Header[]{new BasicHeader(authKey, authValue)};
            }

            String response = "";
            try {
                response = HttpClientUtil.builder().setBaseConfig(flinkConfig)
                        .build()
                        .get(url, headers);
            } catch (Exception e) {
                throw new PluginDefineException(e);
            }
            return response;
        }, yarnConfig);
    }
}
