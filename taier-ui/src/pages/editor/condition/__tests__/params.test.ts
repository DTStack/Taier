import { PARAMS_ENUM } from '@/constant';
import { matchTaskSystemParams, validateConditionParams } from '../const';

jest.mock('@/api', () => ({}));

const branch = (condition: string) => [{ name: '分支', condition, childTaskIdList: [1] }];
const amount = { paramName: 'amount', paramCommand: '1500', type: PARAMS_ENUM.CUSTOM };
const date = { paramName: 'bdp.system.bizdate', paramCommand: 'yyyyMMdd-1', type: PARAMS_ENUM.SYSTEM };

describe('条件分支运行参数', () => {
    it('只自动收集系统参数，并保留手动配置的值', () => {
        expect(matchTaskSystemParams([date], [amount], branch('#amount > 1000 and #bdp.system.bizdate > 0')))
            .toEqual([date, amount]);
        expect(matchTaskSystemParams([date], [], branch('#amount > 1000'))).toEqual([]);
    });

    it('自定义参数优先，删除引用只移除系统参数', () => {
        const customDate = { ...date, type: PARAMS_ENUM.CUSTOM, paramCommand: '20261209' };
        expect(matchTaskSystemParams([date], [customDate], branch('#bdp.system.bizdate > 0')))
            .toEqual([customDate]);
        expect(matchTaskSystemParams([date], [date, amount], branch('true'))).toEqual([amount]);
    });

    it('接受数字、布尔、字符串和时间表达式参数值', () => {
        for (const paramCommand of ['1500', 'true', "'prod'", '$[yyyyMMdd-1]']) {
            expect(validateConditionParams([{ ...amount, paramCommand }], branch('#amount'))).toBeUndefined();
        }
    });

    it('阻止未声明参数、空值、重复名和不合法名称', () => {
        expect(validateConditionParams([], branch('#amount>1000'))).toContain('amount');
        expect(validateConditionParams([{ ...amount, paramCommand: '' }])).toContain('值');
        expect(validateConditionParams([amount, amount])).toContain('重复');
        expect(validateConditionParams([{ ...amount, paramName: '#amount' }])).toContain('参数名称');
        expect(validateConditionParams([amount], branch('${amount} > 1000'))).toBeUndefined();
    });
});
