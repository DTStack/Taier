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

import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.MutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 面向 hdfs 的小工具：按 uri 拆分出文件系统与路径后读取或删除文件，
 * 使调用方不必关心 hdfs 与本地路径的差异
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class FileUtil {

    private static final Logger logger = LoggerFactory.getLogger(FileUtil.class);

    /**
     * HDFS文件路径格式
     */
    private static final String HDFS_PATTERN = "(hdfs://[^/]+)(.*)";

    /** 预编译路径正则，避免每次调用重复编译 */
    private static final Pattern pattern = Pattern.compile(HDFS_PATTERN);

    /** 提交前校验核心包等本地路径，尽早暴露配置错误 */
    public static void checkFileExist(String filePath) {
        if (StringUtils.isNotBlank(filePath)) {
            if (!new File(filePath).exists()) {
                throw new PluginDefineException(String.format("The file jar %s  path is not exist ", filePath));
            }
        }
    }

    /** 以流的方式读取 hdfs 文件（如 job archive），避免整文件载入内存 */
    public static InputStream readStreamFromFile(String filePath, Configuration hadoopConf) throws URISyntaxException, IOException {
        Pair<String, String> pair = parseHdfsUri(filePath);
        if (pair == null) {
            throw new PluginDefineException("can't parse hdfs url from given uriStr:" + filePath);
        }

        String hdfsUri = pair.getLeft();
        String hdfsFilePathStr = pair.getRight();

        // 按 uri 中的 authority 拿 FileSystem，多集群场景下才不会用错默认文件系统
        URI uri = new URI(hdfsUri);
        FileSystem fs = FileSystem.get(uri, hadoopConf);
        Path hdfsFilePath = new Path(hdfsFilePathStr);
        if (!fs.exists(hdfsFilePath)) {
            throw new RuntimeException(String.format("File[%s] not exit in hdfs", filePath));
        }

        return fs.open(hdfsFilePath);
    }

    /** 拆出 hdfs 的 authority 与路径部分；非 hdfs 协议返回 null，由调用方按本地文件处理 */
    private static Pair<String, String> parseHdfsUri(String path) {
        Matcher matcher = pattern.matcher(path);
        if (matcher.find() && matcher.groupCount() == 2) {
            String hdfsUri = matcher.group(1);
            String hdfsPath = matcher.group(2);
            return new MutablePair<>(hdfsUri, hdfsPath);
        } else {
            return null;
        }
    }


    /**
     * delete file
     *
     * @param filePath   path
     * @param hadoopConf config
     */
    public static boolean deleteFile(String filePath, Configuration hadoopConf) throws URISyntaxException, IOException {
        Pair<String, String> pair = parseHdfsUri(filePath);
        // local file
        if (pair == null) {
            File file = new File(filePath);
            if (file.exists()) {
                return file.delete();
            } else {
                return true;
            }
        }

        // hdfs file
        String hdfsUri = pair.getLeft();
        String hdfsFilePathStr = pair.getRight();
        URI uri = new URI(hdfsUri);
        FileSystem fs = FileSystem.get(uri, hadoopConf);
        Path hdfsFilePath = new Path(hdfsFilePathStr);
        if (!fs.exists(hdfsFilePath)) {
            return true;
        }

        return fs.delete(hdfsFilePath, true);
    }
}
