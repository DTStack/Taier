-- KingbaseES8 (40): extend only the standard SYNC field conditions.
-- Safe to reapply. Keep custom fields and unrelated task templates intact.
UPDATE dict
SET dict_value = REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(dict_value,
    '"field":"form.sourceMap.type","isNot":true,"value":"2,4"',
    '"field":"form.sourceMap.type","isNot":true,"value":"2,4,40"'),
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50"',
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,40"'),
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,25"',
    '"field":"form.sourceMap.type","isNot":true,"value":"1,2,3,4,25,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,7,8,25,27,45,50,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,25,64"',
    '"field":"form.targetMap.type","isNot":true,"value":"1,2,3,4,25,64,40"'),
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,6,7,9,25,27,45,50"',
    '"field":"form.targetMap.type","isNot":true,"value":"2,4,6,7,9,25,27,45,50,40"')
WHERE dict_code = 'SYNC' AND type = 17 AND is_deleted = 0;

-- Support upstream and downstream parameters
CREATE TABLE IF NOT EXISTS schedule_task_chain_param (
    id BIGINT NOT NULL AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    task_type TINYINT NOT NULL COMMENT '任务类型',
    param_name VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    type TINYINT NOT NULL COMMENT '参数种类：5 输入参数，6 输出参数',
    father_task_id BIGINT DEFAULT NULL,
    father_param_name VARCHAR(64) COLLATE utf8mb4_bin DEFAULT NULL,
    output_param_type TINYINT DEFAULT NULL COMMENT '输出类型：1 自定义参数，2 常量，3 SQL 计算结果',
    param_command VARCHAR(1024) DEFAULT NULL COMMENT '参数内容',
    flow_id BIGINT DEFAULT NULL COMMENT '工作流 ID',
    gmt_create DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_task_param (task_id, param_name)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS schedule_job_chain_output_param (
    id BIGINT NOT NULL AUTO_INCREMENT,
    job_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    job_type TINYINT NOT NULL COMMENT '运行类型：0 正常调度，1 补数据，2 临时运行',
    task_id BIGINT NOT NULL,
    task_type TINYINT NOT NULL COMMENT '任务类型',
    param_name VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    output_param_type TINYINT NOT NULL,
    param_command VARCHAR(1024) NOT NULL COMMENT '原始参数内容',
    parsed_param_command VARCHAR(1024) DEFAULT NULL COMMENT '替换变量后的计算型参数 SQL',
    param_value MEDIUMTEXT COMMENT '参数值',
    gmt_create DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_job_param (job_id, param_name),
    KEY idx_task_job (task_id, job_type)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE develop_task ADD COLUMN chain_params TEXT NULL;