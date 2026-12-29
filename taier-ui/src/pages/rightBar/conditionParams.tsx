import { useEffect, useState } from 'react';
import { PlusCircleOutlined } from '@ant-design/icons';
import molecule from '@dtinsight/molecule/esm';
import { Button, Collapse, Input, message, Modal, Select, Table, Typography } from 'antd';

import api from '@/api';
import { PARAMS_ENUM } from '@/constant';
import type { IOfflineTaskProps, ITaskVariableProps } from '@/interface';
import type { IRightBarComponentProps } from '@/services/rightBarService';

/** 条件分支的运行参数交互，参数类型使用 Taier 自身支持的类型。 */
export default function ConditionParams({ current }: IRightBarComponentProps) {
    const [visible, setVisible] = useState(false);
    const [systemParams, setSystemParams] = useState<ITaskVariableProps[]>([]);
    const tab = current!.tab!;
    const taskVariables = (tab.data as IOfflineTaskProps).taskVariables || [];

    useEffect(() => {
        api.getCustomParams().then((res) => {
            if (res.code === 1) {
                setSystemParams(res.data || []);
            }
        });
    }, []);

    const update = (variables: ITaskVariableProps[]) => {
        molecule.editor.updateTab({ ...tab, data: { ...tab.data, taskVariables: variables } });
    };

    const updateParam = (index: number, patch: Partial<ITaskVariableProps>) => {
        update(taskVariables.map((param, i) => (i === index ? { ...param, ...patch } : param)));
    };

    return (
        <molecule.component.Scrollbar>
            <div className="taskParams">
                <Collapse className="bg-transparent" bordered={false} defaultActiveKey={['run']}>
                    <Collapse.Panel
                        key="run"
                        header="运行参数"
                        extra={
                            <a
                                onClick={(event) => {
                                    event.stopPropagation();
                                    setVisible(true);
                                }}
                            >
                                系统参数
                            </a>
                        }
                    >
                        <Table<ITaskVariableProps>
                            rowKey="key"
                            size="small"
                            pagination={false}
                            dataSource={taskVariables.map((param, key) => ({ ...param, key }))}
                            scroll={{ x: 460 }}
                            columns={[
                                {
                                    title: '参数名称',
                                    dataIndex: 'paramName',
                                    width: 150,
                                    render: (name, param, index) =>
                                        param.type === PARAMS_ENUM.SYSTEM ? (
                                            <Typography.Text copyable={{ text: `#${name}` }}>
                                                {name}
                                            </Typography.Text>
                                        ) : (
                                            <Input
                                                size="small"
                                                aria-label="参数名称"
                                                placeholder="请填写参数名称"
                                                value={name}
                                                status={
                                                    !/^[a-zA-Z0-9_.]{1,64}$/.test(name) ||
                                                    taskVariables.some(
                                                        (item, i) => i !== index && item.paramName === name
                                                    )
                                                        ? 'error'
                                                        : undefined
                                                }
                                                onChange={(event) =>
                                                    updateParam(index, { paramName: event.target.value })
                                                }
                                            />
                                        ),
                                },
                                {
                                    title: '参数类型',
                                    dataIndex: 'type',
                                    width: 100,
                                    render: (type) =>
                                        type === PARAMS_ENUM.SYSTEM ? (
                                            '系统参数'
                                        ) : (
                                            <Select
                                                size="small"
                                                value={PARAMS_ENUM.CUSTOM}
                                                options={[{ label: '自定义参数', value: PARAMS_ENUM.CUSTOM }]}
                                            />
                                        ),
                                },
                                {
                                    title: '值',
                                    dataIndex: 'paramCommand',
                                    width: 150,
                                    render: (value, param, index) =>
                                        param.type === PARAMS_ENUM.SYSTEM ? (
                                            value
                                        ) : (
                                            <Input
                                                size="small"
                                                aria-label="参数值"
                                                placeholder="请填写参数值"
                                                value={value}
                                                status={!value?.trim() ? 'error' : undefined}
                                                onChange={(event) =>
                                                    updateParam(index, { paramCommand: event.target.value })
                                                }
                                            />
                                        ),
                                },
                                {
                                    title: '操作',
                                    width: 60,
                                    render: (_, param, index) =>
                                        param.type === PARAMS_ENUM.SYSTEM ? (
                                            '-'
                                        ) : (
                                            <a onClick={() => update(taskVariables.filter((item, i) => i !== index))}>
                                                删除
                                            </a>
                                        ),
                                },
                            ]}
                        />
                        <Button
                            type="link"
                            icon={<PlusCircleOutlined />}
                            onClick={() =>
                                update([
                                    ...taskVariables,
                                    { paramName: '', paramCommand: '', type: PARAMS_ENUM.CUSTOM },
                                ])
                            }
                        >
                            添加运行参数
                        </Button>
                    </Collapse.Panel>
                </Collapse>
            </div>
            <Modal title="系统参数" visible={visible} onCancel={() => setVisible(false)} footer={null} width={680}>
                <Table<ITaskVariableProps>
                    rowKey="paramName"
                    size="small"
                    dataSource={systemParams}
                    columns={[
                        {
                            title: '参数名称',
                            dataIndex: 'paramName',
                            render: (name) => (
                                <Typography.Text
                                    copyable={{ text: `#${name}`, onCopy: () => message.success('复制成功') }}
                                >
                                    {name}
                                </Typography.Text>
                            ),
                        },
                        { title: '参数值/日期格式', dataIndex: 'paramCommand' },
                    ]}
                />
            </Modal>
        </molecule.component.Scrollbar>
    );
}
