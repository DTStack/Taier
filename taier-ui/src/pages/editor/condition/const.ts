import { message } from 'antd';

import api from '@/api';
import { PARAMS_ENUM } from '@/constant';

export interface IBranch {
    name: string;
    condition: string;
    childTaskIdList: number[];
    remark?: string;
    taskId?: number | string;
}

export interface IDownStreamTask {
    id: number;
    name: string;
    taskType: number;
}

/**
 * 与标品一致：仅自动收集条件引用的系统参数，自定义参数由用户手动维护。
 * 自定义参数优先于同名系统参数，删除引用后移除自动收集的系统参数。
 */
export function matchTaskSystemParams(
    autoCollectParams: any[],
    taskVariables: any[],
    branchList: IBranch[]
) {
    const customParams = (taskVariables || []).filter((param) => param.type === PARAMS_ENUM.CUSTOM);
    const names = new Set<string>();
    (branchList || []).forEach(({ condition }) => {
        for (const match of (condition || '').matchAll(/#([A-Za-z0-9_.]+)|\$\{([A-Za-z0-9_.]+)\}/g)) {
            names.add(match[1] || match[2]);
        }
    });
    const systemParams = (autoCollectParams || [])
        .filter((param) => names.has(param.paramName) && !customParams.some((p) => p.paramName === param.paramName))
        .map((param) => (taskVariables || []).find((item) => item.paramName === param.paramName) || ({
            paramName: param.paramName,
            paramCommand: param.paramCommand,
            type: PARAMS_ENUM.SYSTEM,
        }));
    return [...systemParams, ...customParams].filter(
        (param, index, all) => index === all.findIndex((p) => p.paramName === param.paramName)
    );
}

/** 保存前校验运行参数，避免无效名称、空值及未声明的条件参数进入调度。 */
export function validateConditionParams(taskVariables: any[] = [], branches: IBranch[] = []): string | undefined {
    const names = new Set<string>();
    for (const param of taskVariables) {
        if (!/^[a-zA-Z0-9_.]{1,64}$/.test(param.paramName || '')) {
            return '参数名称只能由字母、数字、下划线、小数点组成，且长度不超过64个字符';
        }
        if (names.has(param.paramName)) {
            return `存在重复参数配置：${param.paramName}`;
        }
        if (!param.paramCommand?.trim() || param.paramCommand === '$[]') {
            return `请填写参数 ${param.paramName} 的值`;
        }
        names.add(param.paramName);
    }
    for (const { condition } of branches) {
        for (const match of (condition || '').matchAll(/#([A-Za-z0-9_.]+)|\$\{([A-Za-z0-9_.]+)\}/g)) {
            const name = match[1] || match[2];
            if (!names.has(name)) {
                return `请在右侧运行参数中配置参数：${name}`;
            }
        }
    }
    return undefined;
}

/**
 * 获取某个任务的下游一层任务
 *
 * @param taskId 任务 id
 */
export async function getDownStreamOneLevel(
    taskId: number | string
): Promise<{ data: IDownStreamTask[]; success: boolean }> {
    const id = Number(taskId);
    if (!taskId || Number.isNaN(id)) {
        return { data: [], success: false };
    }
    const res = await api.getConditionBranchDownStream({
        taskId: id,
    });
    if (res.code === 1) {
        const children = res.data || [];
        return {
            data: children.map((node: any) => ({
                id: node.taskId,
                name: node.taskName,
                taskType: node.taskType,
            })),
            success: true,
        };
    }
    return { data: [], success: false };
}

/**
 * 过滤掉分支任务所选的下游节点中被删除的节点
 *
 * @param branchList 分支数据
 * @param downStreamTasks 下游一层任务
 * @returns deleted, branchList
 */
export function filterTaskIdInBranchData(branchList: IBranch[], downStreamTasks: IDownStreamTask[]) {
    const downStreamIds = (downStreamTasks || []).map(({ id }) => id);
    const deleted: { name: string; deletedIds: number[] }[] = [];

    const newBranchList = (branchList || []).map((branch) => {
        const childTaskIdList: number[] = [];
        const deletedTaskIdList: number[] = [];
        (branch.childTaskIdList || []).forEach((id) => {
            if (downStreamIds.includes(id)) {
                childTaskIdList.push(id);
            } else {
                deletedTaskIdList.push(id);
            }
        });
        if (deletedTaskIdList.length) {
            deleted.push({ name: branch.name, deletedIds: deletedTaskIdList });
        }
        return { ...branch, childTaskIdList };
    });

    return { deleted, branchList: newBranchList };
}

/**
 * 校验条件分支任务：自动移除被删除的下游任务，并校验每个分支都选择了执行任务
 *
 * @param tabData 当前任务
 * @param updateTaskFields 更新任务字段
 * @param downStreamTasks 下游一层任务（可选）
 */
export async function checkConditionBranchTask(
    tabData: any,
    updateTaskFields: (patch: Record<string, any>) => void,
    downStreamTasks?: IDownStreamTask[]
): Promise<boolean> {
    let oneLevelDownStreamTasks = downStreamTasks;
    if (!oneLevelDownStreamTasks?.length) {
        const res = await getDownStreamOneLevel(tabData?.id);
        if (!res.success) {
            return true;
        }
        oneLevelDownStreamTasks = res.data;
    }

    let branchData: IBranch[] = [];
    try {
        branchData = JSON.parse(tabData?.sqlText || '[]');
    } catch (e) {
        branchData = [];
    }

    const { deleted, branchList: branchDataAfterFilter } = filterTaskIdInBranchData(
        branchData,
        oneLevelDownStreamTasks
    );

    if (deleted.length) {
        const tips =
            deleted
                .map(({ name, deletedIds }) => `分支${name}中，任务ID为${deletedIds.join('、')}的任务`)
                .join(';') + '不在当前分支任务的下游中，已经从分支中移除这些任务';
        message.warning(tips);
        updateTaskFields({ sqlText: JSON.stringify(branchDataAfterFilter) });
    }

    const noTaskBranches = branchDataAfterFilter
        .filter(({ childTaskIdList }) => !childTaskIdList?.length)
        .map(({ name }) => name);

    if (noTaskBranches.length === 0) {
        return true;
    }
    message.error(`分支${noTaskBranches.join('、')}中未选择执行任务！`);
    return false;
}

/**
 * 任务类型 -> 名称（与字典 dict(type=30) 对齐，用于分支弹窗展示）
 */
export const TASK_TYPE_NAME_MAP: Record<number, string> = {
    [-1]: '虚节点',
    0: 'SparkSQL',
    1: 'Spark',
    2: 'SYNC',
    5: 'FlinkSQL',
    6: '实时采集',
    7: 'HiveSQL',
    8: 'OceanBaseSQL',
    10: '工作流',
    11: 'Flink',
    12: 'Python',
    13: 'Shell',
    14: 'ClickHouseSQL',
    15: 'DorisSQL',
    16: 'PySpark',
    17: 'MySQL',
    18: 'Greenplum',
    19: 'GaussDB',
    20: 'PostgreSQL',
    21: 'SQLServer',
    22: 'TiDB',
    23: 'Vertica',
    24: 'MaxCompute',
    25: 'HadoopMR',
    26: 'DATAX',
    27: 'OracleSQL',
    100: '条件分支',
};
