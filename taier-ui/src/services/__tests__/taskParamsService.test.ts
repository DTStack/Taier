import { waitFor } from '@testing-library/react';

import api from '@/api';
import { PARAMS_ENUM } from '@/constant';
import TaskParamsService from '../taskParamsService';

jest.mock('@/api');

describe('Test TaskParamService', () => {
    it('Should support get default system params when constructor', () => {
        (api.getCustomParams as jest.Mock).mockResolvedValue({
            code: 1,
            data: [
                {
                    id: 1,
                    paramCommand: 'test',
                    paramName: 'test',
                    type: PARAMS_ENUM.SYSTEM,
                },
            ],
        });

        const taskParamsService = new TaskParamsService();

        waitFor(() => {
            expect(taskParamsService.getState().systemParams).toEqual([
                { id: 1, paramCommand: 'test', paramName: 'test', type: PARAMS_ENUM.SYSTEM },
            ]);
        });
    });

    it('Should match params', async () => {
        (api.getCustomParams as jest.Mock).mockResolvedValue({
            code: 1,
            data: [
                {
                    id: 1,
                    paramCommand: 'test',
                    paramName: 'test',
                    type: PARAMS_ENUM.SYSTEM,
                },
            ],
        });

        const taskParamsService = new TaskParamsService();

        await waitFor(() => {
            expect(taskParamsService.getState().systemParams).toEqual([
                { id: 1, paramCommand: 'test', paramName: 'test', type: PARAMS_ENUM.SYSTEM },
            ]);
        });

        expect(taskParamsService.matchTaskParams('${test};${a.b}')).toEqual([
            { paramCommand: 'test', paramName: 'test', type: PARAMS_ENUM.SYSTEM },
            { paramCommand: '', paramName: 'a.b', type: PARAMS_ENUM.CUSTOM },
        ]);
        expect(
            taskParamsService.matchTaskParams('${test};${a.b};${local}', '[{"type":5,"paramName":"a.b"}]')
        ).toEqual([
            { paramCommand: 'test', paramName: 'test', type: PARAMS_ENUM.SYSTEM },
            { paramCommand: '', paramName: 'local', type: PARAMS_ENUM.CUSTOM },
        ]);
        const task = {
            value: 'select ${a.b}, ${local}',
            chainParams: '[{"type":5,"paramName":"a.b"}]',
            taskVariables: [{ paramName: 'local', paramCommand: '42', type: PARAMS_ENUM.CUSTOM }],
        } as Parameters<typeof taskParamsService.getTaskVariables>[0];
        expect(taskParamsService.getTaskVariables(task)).toEqual(task.taskVariables);
        expect(
            taskParamsService.getTaskVariables({ ...task, chainParams: '[{"type":5,"paramName":"renamed"}]' })
        ).toEqual([
            { paramName: 'a.b', paramCommand: '', type: PARAMS_ENUM.CUSTOM },
            ...task.taskVariables!,
        ]);
        expect(taskParamsService.getTaskVariables({ ...task, value: 'select ${newParam}' })).toEqual([
            { paramName: 'newParam', paramCommand: '', type: PARAMS_ENUM.CUSTOM },
        ]);
    });
});
