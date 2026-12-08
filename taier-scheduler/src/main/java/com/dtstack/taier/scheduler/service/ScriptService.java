package com.dtstack.taier.scheduler.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.dtstack.taier.common.enums.EScheduleJobType;
import com.dtstack.taier.common.env.EnvironmentContext;
import com.dtstack.taier.common.exception.TaierDefineException;
import com.dtstack.taier.common.util.TaskParamsUtils;
import com.dtstack.taier.dao.domain.ScheduleJob;
import com.dtstack.taier.dao.domain.ScheduleJobChainOutputParam;
import com.dtstack.taier.dao.domain.ScheduleTaskShade;
import com.dtstack.taier.dao.dto.ScheduleTaskParamShade;
import com.dtstack.taier.pluginapi.constrant.ConfigConstant;
import com.dtstack.taier.pluginapi.enums.EDeployMode;
import com.dtstack.taier.scheduler.PluginWrapper;
import com.dtstack.taier.scheduler.executor.DatasourceOperator;
import com.dtstack.taier.scheduler.server.pipeline.JobParamReplace;
import com.dtstack.taier.scheduler.utils.FileUtil;
import com.dtstack.taier.scheduler.utils.ScriptUtil;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 处理脚本类型任务参数
 */
@Service
public class ScriptService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScriptService.class);

    public static final String CHAIN_OUTPUT_DIR = "chainOutputDir";
    public static final String CHAIN_OUTPUT_FILES = "chainOutputFiles";

    private static final String OUTPUT_FILES_PROPERTY = "internal.application.outputfiles";
    private static final String OUTPUT_PARENT_PROPERTY = "internal.application.output.parentdir";

    @Autowired
    private ClusterService clusterService;

    @Autowired
    private EnvironmentContext environmentContext;

    @Autowired
    private DatasourceOperator datasourceOperator;

    @Autowired
    private PluginWrapper pluginWrapper;

    @Autowired
    private ScheduleChainParamService scheduleChainParamService;

    /**
     * 处理脚本参数
     * on-yarn sqlText 上传到 hdfs 得到路径后，替换占位符
     * standalone 处理脚本参数得到command
     *
     * @param actionParam
     * @param task
     * @param taskParamsToReplace
     * @param scheduleJob
     * @throws Exception
     */
    public void handScriptParams(Map<String, Object> actionParam, ScheduleTaskShade task, List<ScheduleTaskParamShade> taskParamsToReplace, ScheduleJob scheduleJob) throws IOException {

        Integer taskType = task.getTaskType();
        String sqlText = Objects.toString(actionParam.get("sqlText"), "");
        if (StringUtils.isEmpty(sqlText)) {
            throw new TaierDefineException("sqlText can't null or empty string");
        }
        if (CollectionUtils.isNotEmpty(taskParamsToReplace)) {
            sqlText = JobParamReplace.paramReplace(sqlText, taskParamsToReplace, scheduleJob.getCycTime());
        }
        if (EScheduleJobType.SHELL.getVal().equals(taskType)) {
            sqlText = sqlText.replaceAll("\r\n", System.getProperty("line.separator"));
        }

        // 区分任务的类型 on-yarn 还是 standalone
        EDeployMode deployMode = EDeployMode.STANDALONE;
        if (EScheduleJobType.SHELL.getType().equals(taskType)
                || EScheduleJobType.PYTHON.getType().equals(taskType)) {
            deployMode = TaskParamsUtils.parseDeployTypeByTaskParams(task.getTaskParams(), null);
        }

        List<ScheduleJobChainOutputParam> outputs = Boolean.TRUE.equals(actionParam.get("chainOutput"))
                ? scheduleChainParamService.listScriptOutputs(scheduleJob.getJobId())
                : Collections.emptyList();
        if (EDeployMode.RUN_ON_YARN.equals(deployMode)) {
            if (!outputs.isEmpty()) {
                String taskParams = Objects.toString(actionParam.get("taskParams"), "");
                String parent = StringUtils.substringBeforeLast(outputs.get(0).getParamValue(), "/");
                String names = outputs.stream().map(ScriptService::outputFileName).collect(Collectors.joining(","));
                actionParam.put("taskParams", taskParams + "\n" + OUTPUT_FILES_PROPERTY + "=" + names
                        + "\n" + OUTPUT_PARENT_PROPERTY + "=" + parent);
                sqlText = appendOutputs(sqlText, taskType, null, outputs, taskParamsToReplace, scheduleJob.getCycTime());
            }
            dealScriptExeParams(actionParam, task, scheduleJob, sqlText);
        }
        if (EDeployMode.STANDALONE.equals(deployMode)) {
            dealScriptStandAloneParams(actionParam, task, scheduleJob, sqlText, outputs, taskParamsToReplace);
        }
    }

    /**
     * 处理脚本类型任务 exeArgs参数信息
     *
     * @param actionParam
     * @param task
     * @param scheduleJob
     * @param sqlText
     */
    private void dealScriptExeParams(Map<String, Object> actionParam, ScheduleTaskShade task, ScheduleJob scheduleJob,
                                     String sqlText) {
        String exeArgs = Objects.toString(actionParam.get("exeArgs"), "");
        JSONObject exeArgsJson = JSONObject.parseObject(exeArgs);
        String hdfsPath = uploadToHdfs(sqlText, task, scheduleJob);
        exeArgsJson.put("--files", hdfsPath);
        actionParam.put("exeArgs", exeArgsJson.toJSONString());
    }
    /**
     * 将脚本上传到 hdfs
     *
     * @param sqlText
     * @param task
     * @param scheduleJob
     * @return
     */
    private String uploadToHdfs(String sqlText, ScheduleTaskShade task, ScheduleJob scheduleJob) {
        JSONObject pluginInfo = clusterService.pluginInfoJSON(task.getTenantId(), task.getTaskType(), EDeployMode.RUN_ON_YARN.getType(), null, null);
        String hdfsPath = environmentContext.getHdfsTaskPath() + (FileUtil.getUploadFileName(task.getTaskType(), scheduleJob.getJobId()));
        return datasourceOperator.uploadToHdfs(pluginInfo, task.getTenantId(), sqlText, hdfsPath);
    }

    private void dealScriptStandAloneParams(Map<String, Object> actionParam, ScheduleTaskShade task, ScheduleJob scheduleJob,
                                            String sqlText, List<ScheduleJobChainOutputParam> outputs,
                                            List<ScheduleTaskParamShade> ordinaryParams) throws IOException {
        // 获取组件信息
        Map<String, Object> pluginInfo = pluginWrapper.wrapperPluginInfo(task.getTaskType(), task.getTaskParams(), task.getComputeType(),
                task.getComponentVersion(), task.getTenantId(), task.getQueueName());
        JSONObject pluginInfoJson = new JSONObject(pluginInfo);

        String command = "";

        // 区分任务类型 shell、python2、python3
        String commandConfigPath = pluginInfoJson.getString(ConfigConstant.COMPONENT_EXECUTE_DIR);

        String commandFilePath =  String.format("%s/file", commandConfigPath);
        String localOutputDir = new File(commandFilePath, scheduleJob.getJobId()).getAbsolutePath();
        sqlText = appendOutputs(sqlText, task.getTaskType(), localOutputDir, outputs, ordinaryParams, scheduleJob.getCycTime());
        String logFilePath = String.format("%s/log/%s.log", commandConfigPath, scheduleJob.getJobId());
        FileUtils.writeStringToFile(new File(logFilePath), "", StandardCharsets.UTF_8);

        if (EScheduleJobType.SHELL.getType().equals(task.getTaskType())) {
            command = ScriptUtil.buildShellCommand(String.format("%s/%s/%s.sh", commandFilePath, scheduleJob.getJobId(), scheduleJob.getJobName()), sqlText);
        }
        if (EScheduleJobType.PYTHON.getType().equals(task.getTaskType())) {
            // 处理python任务版本信息
            JSONObject exeArgsJson = JSONObject.parseObject(actionParam.get("exeArgs").toString());
            String pythonVersion = exeArgsJson.getString(ConfigConstant.APP_TYPE);
            String pythonBinPath = "";
            if ("python3".equalsIgnoreCase(pythonVersion)) {
                pythonBinPath = pluginInfoJson.getString(ConfigConstant.COMPONENT_PYTHON_3_BIN);
            }
            if ("python2".equalsIgnoreCase(pythonVersion)) {
                pythonBinPath = pluginInfoJson.getString(ConfigConstant.COMPONENT_PYTHON_2_BIN);
            }
            if (StringUtils.isBlank(pythonBinPath)) {
                throw new TaierDefineException(String.format("jobId: %s 未匹配到对应的python版本信息", scheduleJob.getJobId()));
            }
            command = ScriptUtil.buildPythonCommand(String.format("%s/%s/%s.py", commandFilePath, scheduleJob.getJobId(), scheduleJob.getJobName()),
                    sqlText, pythonBinPath);
        }

        JSONObject shellParams = new JSONObject();
        shellParams.put("shellCommand", command);
        shellParams.put("shellLogPath", logFilePath);
        if (!outputs.isEmpty()) {
            shellParams.put(CHAIN_OUTPUT_DIR, localOutputDir);
            shellParams.put(CHAIN_OUTPUT_FILES, outputs.stream().map(ScriptService::outputFileName).collect(Collectors.toList()));
        }

        actionParam.put("shellParams", shellParams.toJSONString());
    }

    static String appendOutputs(String script, Integer taskType, String directory, List<ScheduleJobChainOutputParam> outputs,
                                List<ScheduleTaskParamShade> ordinaryParams, String cycTime) {
        if (outputs.isEmpty()) {
            return script;
        }
        boolean shell = EScheduleJobType.SHELL.getType().equals(taskType);
        StringBuilder result = new StringBuilder(script);
        if (shell) {
            result.append("\n[ \"$?\" -eq 0 ] || exit 1\n");
        }
        for (ScheduleJobChainOutputParam output : outputs) {
            String name = outputFileName(output);
            String file = directory == null ? name : new File(directory, name).getPath();
            String command = JobParamReplace.paramReplace(output.getParamCommand(), ordinaryParams, cycTime);
            if (shell) {
                result.append("\n{\n").append(command).append("\n} > '")
                        .append(file.replace("'", "'\\''")).append("' || exit $?\n");
            } else {
                // 使用与原任务相同的 Python 会话，并在输出语句执行后恢复标准输出。
                result.append("\nimport sys as _taier_sys\n_taier_stdout = _taier_sys.stdout\nwith open(")
                        .append(JSON.toJSONString(file)).append(", 'w') as _taier_output:\n")
                        .append("    _taier_sys.stdout = _taier_output\n    try:\n        pass\n");
                for (String line : command.split("\\r?\\n", -1)) {
                    result.append("        ").append(line).append('\n');
                }
                result.append("    finally:\n        _taier_sys.stdout = _taier_stdout\n");
            }
        }
        return result.toString();
    }

    private static String outputFileName(ScheduleJobChainOutputParam output) {
        return StringUtils.substringAfterLast(output.getParamValue(), "/");
    }

    public static void cleanLocalOutputs(String shellParams) {
        JSONObject local = JSON.parseObject(shellParams);
        if (local == null || !local.containsKey(CHAIN_OUTPUT_DIR)) {
            return;
        }
        JSONArray names = local.getJSONArray(CHAIN_OUTPUT_FILES);
        if (names == null) {
            return;
        }
        for (int i = 0; i < names.size(); i++) {
            String name = names.getString(i);
            if (name != null && name.matches("output_[0-9a-f]{32}")) {
                try {
                    Files.deleteIfExists(Paths.get(local.getString(CHAIN_OUTPUT_DIR), name));
                } catch (IOException e) {
                    LOGGER.warn("清理脚本本地输出失败：{}", name, e);
                }
            }
        }
    }

}
