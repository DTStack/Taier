import { useEffect, useRef } from 'react';
import { Form, FormInstance, Input, Modal, Table } from 'antd';

import type { IBranch, IDownStreamTask } from './const';
import { TASK_TYPE_NAME_MAP } from './const';

const FormItem = Form.Item;
const TextArea = Input.TextArea;

interface IProps {
    visible: boolean;
    isEdit: boolean;
    branchData: Partial<IBranch>;
    branchList: IBranch[];
    downStreamTasks: IDownStreamTask[];
    onModalOk: (branchData: IBranch, isEdit?: boolean) => void;
    onCancel: () => void;
}

const BranchModal = (props: IProps) => {
    const {
        visible,
        isEdit,
        branchData,
        branchList,
        downStreamTasks,
        onModalOk,
        onCancel,
    } = props;
    const formRef = useRef<FormInstance>(null);

    useEffect(() => {
        if (visible) {
            formRef.current?.resetFields();
            formRef.current?.setFieldsValue(branchData || {});
        }
    }, [visible, branchData]);

    const noRepeatedBranchNameRule = (_: any, value: string, callback: (error?: string) => void) => {
        const existNameArr = branchList.map(({ name }) => name);
        const names = isEdit
            ? existNameArr.filter((name) => branchData?.name !== name)
            : existNameArr;
        callback(names.includes(value) ? '该分支名称已存在' : undefined);
    };

    const onOk = () => {
        formRef.current?.validateFields().then((values) => {
            onModalOk(values as IBranch, isEdit);
        });
    };

    return (
        <Modal
            className="condition-branch-modal"
            title={isEdit ? '编辑分支' : '添加分支'}
            visible={visible}
            maskClosable={false}
            onCancel={onCancel}
            onOk={onOk}
        >
            <Form autoComplete="off" ref={formRef} labelCol={{ span: 5 }} wrapperCol={{ span: 18 }}>
                <FormItem
                    label="分支名称"
                    name="name"
                    initialValue={branchData?.name}
                    rules={[
                        { required: true, message: '请输入分支名称' },
                        { max: 64, message: '分支名称不能超过64个字符' },
                        { validator: noRepeatedBranchNameRule },
                    ]}
                >
                    <Input placeholder="请输入" />
                </FormItem>
                <FormItem
                    label="分支条件"
                    name="condition"
                    initialValue={branchData?.condition}
                    rules={[
                        { required: true, message: '请输入分支条件' },
                        { max: 256, message: '分支条件不能超过256个字符' },
                    ]}
                >
                    <TextArea placeholder="请输入，如：#amount > 1000" />
                </FormItem>
                <FormItem
                    label="执行任务"
                    name="childTaskIdList"
                    initialValue={branchData?.childTaskIdList || []}
                    rules={[{ required: true, message: '请选择执行任务' }]}
                >
                    <TaskSelector tasks={downStreamTasks} />
                </FormItem>
                <FormItem
                    label="说明"
                    name="remark"
                    initialValue={branchData?.remark}
                    rules={[{ max: 255, message: '分支说明不能超过255个字符' }]}
                >
                    <TextArea placeholder="请输入" />
                </FormItem>
            </Form>
        </Modal>
    );
};

/**
 * 从下游一层任务中选择执行任务
 */
const TaskSelector = ({
    tasks,
    value,
    onChange,
}: {
    tasks: IDownStreamTask[];
    value?: number[];
    onChange?: (value: number[]) => void;
}) => {
    return (
        <Table
            rowKey="id"
            size="small"
            pagination={false}
            dataSource={tasks}
            rowSelection={{
                selectedRowKeys: value || [],
                onChange: (keys) => onChange?.(keys as number[]),
            }}
            columns={[
                { title: '任务名称', dataIndex: 'name', ellipsis: true },
                {
                    title: '任务类型',
                    dataIndex: 'taskType',
                    render: (text: number) => TASK_TYPE_NAME_MAP[text] || '未知',
                },
            ]}
        />
    );
};

export default BranchModal;
