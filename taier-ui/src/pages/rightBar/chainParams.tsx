import { useState } from 'react';
import { Button, Input, Select, Space, Typography } from 'antd';

import api from '@/api';
import { PARAMS_ENUM, TASK_TYPE_ENUM } from '@/constant';
import type { IOfflineTaskProps } from '@/interface';

interface ChainParam {
    type: number;
    paramName?: string;
    fatherTaskId?: number;
    fatherParamName?: string;
    outputParamType?: number;
    paramCommand?: string;
}

export default function ChainParams({
    task,
    onChange,
}: {
    task: IOfflineTaskProps;
    onChange: (value: string) => void;
}) {
    const [sources, setSources] = useState<Record<number, { names?: string[]; loading: boolean; error?: boolean }>>({});
    let params: ChainParam[];
    try {
        params = JSON.parse(task.chainParams || '[]');
        if (!Array.isArray(params)) throw new Error();
    } catch {
        return <Typography.Text type="danger">上下游参数配置格式无效，请检查已保存的数据。</Typography.Text>;
    }

    const dependencies = (task.dependencyTasks || [])
        .filter(({ id }) => id !== task.id)
        .map(({ id, name }) => ({ value: id, label: name }));
    const update = (index: number, patch: Partial<ChainParam>) =>
        onChange(JSON.stringify(params.map((param, i) => (i === index ? { ...param, ...patch } : param))));
    const remove = (index: number) => onChange(JSON.stringify(params.filter((_, i) => i !== index)));

    const loadOutputs = async (id: number) => {
        if (sources[id]?.loading) return;
        setSources((state) => ({ ...state, [id]: { ...state[id], loading: true, error: false } }));
        try {
            const response = await api.getOfflineTaskByID<IOfflineTaskProps>({ id });
            if (response.code !== 1 || !response.data) throw new Error();
            const outputs: ChainParam[] = JSON.parse(response.data.chainParams || '[]');
            const names = outputs.filter((param) => param.type === 6 && param.paramName).map((p) => p.paramName!);
            setSources((state) => ({ ...state, [id]: { names: [...new Set(names)], loading: false } }));
        } catch {
            setSources((state) => ({ ...state, [id]: { loading: false, error: true } }));
        }
    };

    return (
        <Space direction="vertical" className="w-full">
            <Typography.Text strong>输入参数</Typography.Text>
            {params.map((param, index) => {
                if (param.type !== 5) return null;
                const sourceId = param.fatherTaskId;
                const linked = dependencies.some(({ value }) => value === sourceId);
                const source = sourceId === undefined ? undefined : sources[sourceId];
                return (
                    <Space key={index} wrap>
                        <Input
                            aria-label="输入参数名称"
                            placeholder="参数名称"
                            value={param.paramName}
                            onChange={(event) => update(index, { paramName: event.target.value })}
                        />
                        <Select
                            aria-label="来源任务"
                            placeholder="来源任务"
                            style={{ width: 150 }}
                            options={dependencies}
                            value={linked ? sourceId : undefined}
                            status={sourceId !== undefined && !linked ? 'error' : undefined}
                            onChange={(id: number) => {
                                update(index, { fatherTaskId: id, fatherParamName: undefined });
                                void loadOutputs(id);
                            }}
                        />
                        <Select
                            aria-label="来源参数"
                            placeholder="来源参数"
                            style={{ width: 150 }}
                            disabled={!linked}
                            value={linked ? param.fatherParamName : undefined}
                            loading={source?.loading}
                            options={source?.names?.map((name) => ({ value: name, label: name }))}
                            notFoundContent={
                                source?.loading
                                    ? '正在加载…'
                                    : source?.error
                                    ? '加载失败，重新打开重试'
                                    : '暂无输出参数'
                            }
                            onDropdownVisibleChange={(open) => {
                                if (open && linked && sourceId !== undefined) void loadOutputs(sourceId);
                            }}
                            onChange={(name: string) => update(index, { fatherParamName: name })}
                        />
                        <Button type="link" danger onClick={() => remove(index)}>
                            删除
                        </Button>
                        {sourceId !== undefined && !linked && (
                            <Typography.Text type="danger">来源任务已不在依赖列表中</Typography.Text>
                        )}
                    </Space>
                );
            })}
            <Button
                type="dashed"
                disabled={!dependencies.length}
                onClick={() => onChange(JSON.stringify([...params, { type: 5 }]))}
            >
                添加任务输入参数
            </Button>
            {!dependencies.length && <Typography.Text type="secondary">请先在调度配置中添加上游依赖</Typography.Text>}
            <Typography.Text strong>输出参数</Typography.Text>
            {params.map(
                (param, index) =>
                    param.type === 6 && (
                        <Space key={index} wrap>
                            <Input
                                aria-label="输出参数名称"
                                placeholder="参数名称"
                                value={param.paramName}
                                onChange={(event) => update(index, { paramName: event.target.value })}
                            />
                            <Select
                                aria-label="输出类型"
                                style={{ width: 140 }}
                                value={param.outputParamType}
                                options={[
                                    { value: 1, label: '自定义参数' },
                                    { value: 2, label: '常量' },
                                    { value: 3, label: '计算结果' },
                                ]}
                                onChange={(type: number) =>
                                    update(index, { outputParamType: type, paramCommand: undefined })
                                }
                            />
                            {param.outputParamType === 1 ? (
                                <Select
                                    aria-label="自定义参数"
                                    placeholder="选择参数"
                                    style={{ width: 150 }}
                                    value={param.paramCommand}
                                    options={(task.taskVariables || [])
                                    .filter((p) => p.type === PARAMS_ENUM.CUSTOM)
                                        .map((p) => ({ value: p.paramName, label: p.paramName }))}
                                    onChange={(name: string) => update(index, { paramCommand: name })}
                                />
                            ) : (
                                <Input.TextArea
                                    aria-label="输出内容"
                                    placeholder={param.outputParamType === 3 ? '查询 SQL 或脚本命令' : '常量值'}
                                    value={param.paramCommand}
                                    onChange={(event) => update(index, { paramCommand: event.target.value })}
                                />
                            )}
                            <Button type="link" danger onClick={() => remove(index)}>
                                删除
                            </Button>
                        </Space>
                    )
            )}
            <Button
                type="dashed"
                disabled={task.taskType === TASK_TYPE_ENUM.SYNC}
                onClick={() => onChange(JSON.stringify([...params, { type: 6, outputParamType: 2 }]))}
            >
                添加输出参数
            </Button>
        </Space>
    );
}
