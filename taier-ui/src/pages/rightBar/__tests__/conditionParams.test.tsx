import molecule from '@dtinsight/molecule/esm';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';

import api from '@/api';
import { PARAMS_ENUM } from '@/constant';
import ConditionParams from '../conditionParams';

jest.mock('@/api');

const amount = { paramName: 'amount', paramCommand: '1500', type: PARAMS_ENUM.CUSTOM };
const current = (taskVariables: any[], id = 8) => ({ tab: { id, data: { taskVariables } } } as any);

describe('条件分支右侧运行参数', () => {
    beforeEach(() => {
        jest.clearAllMocks();
        (api.getCustomParams as jest.Mock).mockResolvedValue({ code: 1, data: [] });
    });

    it('支持手动新增、修改和删除自定义参数', async () => {
        const { rerender } = render(<ConditionParams current={current([])} />);
        fireEvent.click(screen.getByText('添加运行参数'));
        expect(molecule.editor.updateTab).toHaveBeenLastCalledWith(expect.objectContaining({
            data: { taskVariables: [{ paramName: '', paramCommand: '', type: PARAMS_ENUM.CUSTOM }] },
        }));
        rerender(<ConditionParams current={current([amount])} />);
        fireEvent.change(screen.getByLabelText('参数值'), { target: { value: '500' } });
        expect(molecule.editor.updateTab).toHaveBeenLastCalledWith(expect.objectContaining({
            data: { taskVariables: [{ ...amount, paramCommand: '500' }] },
        }));
        expect(amount.paramCommand).toBe('1500');
        fireEvent.click(screen.getByText('删除'));
        expect(molecule.editor.updateTab).toHaveBeenLastCalledWith(expect.objectContaining({
            data: { taskVariables: [] },
        }));
        await waitFor(() => expect(api.getCustomParams).toHaveBeenCalled());
    });

    it('切换任务使用当前参数值，系统参数只读', async () => {
        const { rerender } = render(<ConditionParams current={current([amount])} />);
        rerender(<ConditionParams current={current([{ ...amount, paramCommand: '800' }], 12)} />);
        expect(screen.getByLabelText('参数值')).toHaveValue('800');
        rerender(<ConditionParams current={current([
            { paramName: 'bdp.system.bizdate', paramCommand: 'yyyyMMdd-1', type: PARAMS_ENUM.SYSTEM },
        ])}
        />);
        expect(screen.queryByLabelText('参数值')).not.toBeInTheDocument();
        expect(screen.queryByText('删除')).not.toBeInTheDocument();
        expect(screen.getByText('yyyyMMdd-1')).toBeInTheDocument();
        await waitFor(() => expect(api.getCustomParams).toHaveBeenCalled());
    });
});
