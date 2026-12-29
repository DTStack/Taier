import { useEffect, useState } from 'react';
import molecule from '@dtinsight/molecule';
import type { IEditorTab } from '@dtinsight/molecule/esm/model';
import { connect } from '@dtinsight/molecule/esm/react';
import { Button, Divider, Empty, Modal, Table } from 'antd';

import api from '@/api';
import type { IOfflineTaskProps } from '@/interface';
import BranchModal from './branchModal';
import {
    checkConditionBranchTask,
    getDownStreamOneLevel,
    IBranch,
    IDownStreamTask,
    matchTaskSystemParams,
} from './const';
import './index.scss';

const ConditionBranch = connect(molecule.editor, ({ current }: molecule.model.IEditor) => {
    const tab = current?.tab as IEditorTab | undefined;
    const tabData = tab?.data as (IOfflineTaskProps & { sqlText?: string; flowId?: number }) | undefined;

    const [branchList, setBranchList] = useState<IBranch[]>([]);
    const [downStreamTasks, setDownStreamTasks] = useState<IDownStreamTask[]>([]);
    const [globalParams, setGlobalParams] = useState<any[] | null>(null);
    const [visible, setVisible] = useState(false);
    const [isEdit, setIsEdit] = useState(false);
    const [editingBranch, setEditingBranch] = useState<Partial<IBranch>>({});
    const [editingIndex, setEditingIndex] = useState(0);

    useEffect(() => {
        // 拉取全局/系统参数，用于分支条件中 #param 的自动收集
        api.getCustomParams({}).then((res) => {
            if (res.code === 1) {
                setGlobalParams(res.data || []);
            }
        });
    }, []);

    const updateTaskFields = (patch: Record<string, any>) => {
        if (!tab) {
            return;
        }
        molecule.editor.updateTab({ ...tab, data: { ...tab.data, ...patch } } as IEditorTab);
    };

    useEffect(() => {
        try {
            setBranchList(JSON.parse(tabData?.sqlText || '[]'));
        } catch (e) {
            setBranchList([]);
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [tabData?.id, tabData?.sqlText]);

    useEffect(() => {
        if (!tabData || !globalParams) return;
        let branches: IBranch[];
        try {
            branches = JSON.parse(tabData.sqlText || '[]');
        } catch {
            return;
        }
        const taskVariables = matchTaskSystemParams(globalParams, tabData.taskVariables || [], branches);
        if (JSON.stringify(taskVariables) !== JSON.stringify(tabData.taskVariables || [])) {
            updateTaskFields({ taskVariables });
        }
    }, [tabData?.id, tabData?.sqlText, globalParams]);

    useEffect(() => {
        // eslint-disable-next-line @typescript-eslint/no-use-before-define
        initDownStreamTasks();
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [tabData?.id, tabData?.flowId]);

    const initDownStreamTasks = async () => {
        const { data, success } = await getDownStreamOneLevel(tabData?.id as number);
        if (success) {
            setDownStreamTasks(data);
            // eslint-disable-next-line @typescript-eslint/no-use-before-define
            checkConditionBranchTask(tabData, updateTaskFields, data);
        }
    };

    const updateTabData = (next: IBranch[]) => {
        const nextWithTaskId = next.map((branch) => ({ ...branch, taskId: tabData?.id }));
        const taskVariables = matchTaskSystemParams(
            globalParams || [],
            tabData?.taskVariables || [],
            nextWithTaskId
        );
        updateTaskFields({
            sqlText: JSON.stringify(nextWithTaskId),
            taskVariables,
        });
    };

    const addOrEditBranch = (branchData: IBranch, edit = false) => {
        let newBranchList = [...branchList];
        if (edit) {
            newBranchList.splice(editingIndex, 1, branchData);
        } else {
            newBranchList = [...newBranchList, branchData];
        }
        updateTabData(newBranchList);
        setVisible(false);
        setEditingBranch({});
    };

    const removeBranch = (record: IBranch) => {
        Modal.confirm({
            title: '删除分支',
            content: `确认删除分支${record.name}？`,
            onOk: () => {
                updateTabData(branchList.filter((branch) => branch.name !== record.name));
            },
        });
    };

    const initColumns = () => [
        { title: '分支名称', dataIndex: 'name', width: '23%', ellipsis: true, className: 'dev-branch-task__name' },
        {
            title: '分支条件',
            dataIndex: 'condition',
            width: '25%',
            ellipsis: true,
            render: (condition: string) => <span className="dev-branch-task__condition">{condition}</span>,
        },
        {
            title: '执行任务',
            dataIndex: 'childTaskIdList',
            width: '20%',
            ellipsis: true,
            render: (text: number[]) =>
                text?.length
                    ? text
                          .map(
                              (taskId) =>
                                  downStreamTasks.find(({ id }) => id === taskId)?.name || taskId
                          )
                          .join('、')
                    : '',
        },
        { title: '说明', dataIndex: 'remark', width: '20%', ellipsis: true, className: 'dev-branch-task__remark' },
        {
            title: '操作',
            dataIndex: 'operation',
            width: '12%',
            render: (_: any, record: IBranch, index: number) => (
                <span className="dev-branch-task__actions">
                    <a
                        onClick={() => {
                            setVisible(true);
                            setIsEdit(true);
                            setEditingBranch(record);
                            setEditingIndex(index);
                        }}
                    >
                        编辑
                    </a>
                    <Divider type="vertical" />
                    <a className="dev-branch-task__delete" onClick={() => removeBranch(record)}>删除</a>
                </span>
            ),
        },
    ];

    if (!tabData) {
        return null;
    }

    return (
        <div className="dev-branch-task">
            <div className="dev-branch-task__header">
                <div className="dev-branch-task__heading">
                    <h3>分支列表</h3>
                    <span className="dev-branch-task__count">{branchList.length} 个分支</span>
                </div>
                <Button
                    type="primary"
                    onClick={() => {
                        setIsEdit(false);
                        setEditingBranch({});
                        setVisible(true);
                    }}
                >
                    添加分支
                </Button>
            </div>
            <Table
                dataSource={branchList}
                columns={initColumns() as any}
                rowKey="name"
                pagination={false}
                size="middle"
                className="dev-branch-task__table"
                scroll={{ x: 820 }}
                locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无分支，点击“添加分支”开始配置" /> }}
            />
            <BranchModal
                visible={visible}
                isEdit={isEdit}
                branchData={editingBranch}
                branchList={branchList}
                downStreamTasks={downStreamTasks}
                onModalOk={addOrEditBranch}
                onCancel={() => {
                    setVisible(false);
                    setEditingBranch({});
                }}
            />
        </div>
    );
});

export default ConditionBranch;
