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

import com.dtstack.taier.pluginapi.JarFileInfo;
import com.dtstack.taier.pluginapi.exception.PluginDefineException;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * 解析 SQL 中的 add jar / add file 语句，把资源声明从 SQL 中提取出来单独下载，
 * 避免把本地路径直接交给引擎
 * @author qiuyun
 * @version 1.0
 * @date 2026-10-28 15:31
 */
public class FileParserHelper {

	/** 匹配 "ADD JAR WITH path [AS mainClass]"，行首为 -- 的注释行不参与匹配 */
	private static final Pattern jarFilePattern = Pattern.compile("^(?!--)(?i)\\s*add\\s+jar\\s+with\\s+(\\S+)(\\s+AS\\s+(\\S+))?");

	/** 匹配 "ADD FILE WITH path [RENAME name]"，同样排除注释行 */
	private static final Pattern resourceFilePattern = Pattern.compile("^(?!--)(?i)\\s*add\\s+file\\s+with\\s+(\\S+)?(\\s+rename\\s+(\\S+))?");

	/** 提取 jar 路径与可选主类，供提交时定位附件包 */
	public static JarFileInfo parseJarFile(String sql) {

		Matcher matcher = jarFilePattern.matcher(sql);
		if(!matcher.find()){
			throw new PluginDefineException("not a addJar operator:" + sql);
		}

		JarFileInfo jarFileInfo = new JarFileInfo();
		jarFileInfo.setJarPath(matcher.group(1));

		if(matcher.groupCount() == 3){
			jarFileInfo.setMainClass(matcher.group(3));
		}

		return jarFileInfo;
	}

	/** 判断语句是否为 add jar，用于在提交前挑出需要下载的 jar */
	public static boolean verifyJar(String sql){
		return jarFilePattern.matcher(sql).find();
	}

	/** 取出资源文件的原始路径 */
	public static File getResourceFile(String sql) {
		Matcher matcher = resourceFilePattern.matcher(sql);
		if(!matcher.find()){
			throw new PluginDefineException("Get Resource File Error: " + sql);
		}
		String filePath = matcher.group(1);
		return new File(filePath);
	}

	/** 取 rename 后的文件名，未指定 rename 时沿用原文件名，保证本地落地名与声明一致 */
	public static String getResourceFileName(String sql) {
		Matcher matcher = resourceFilePattern.matcher(sql);
		if(!matcher.find()){
			throw new PluginDefineException("Get Resource File Name Error: " + sql);
		}

		String fileName = matcher.group(3);
		if (StringUtils.isBlank(fileName)) {
			fileName = getResourceFile(sql).getName();
		}
		return fileName;
	}

	/** 判断语句是否为 add file */
	public static boolean verifyResource(String sql){
		return resourceFilePattern.matcher(sql).find();
	}

	/**
	 * handle add jar statements and comment statements on the same line
	 * " --desc \n\n ADD JAR WITH xxxx"
	 */
	public static String handleSql(String sql) {
		String[] sqls = sql.split("\\n");
		for (String s: sqls) {
			if (verifyJar(s)) {
				return s;
			}

			if (verifyResource(s)) {
				return s;
			}
		}
		return sql;
	}


}
