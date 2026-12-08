/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import { Component } from '@dtinsight/molecule/esm/react';

import api from '@/api';
import { PARAMS_ENUM, TASK_TYPE_ENUM } from '@/constant';
import type { IOfflineTaskProps } from '@/interface';

export interface IParamsProps {
    id?: number;
    paramCommand: string;
    paramName: string;
    type: PARAMS_ENUM;
}

export function getChainInputNames(chainParams?: string): Set<string> {
    try {
        const params: { type: number; paramName?: string }[] = JSON.parse(chainParams || '[]');
        if (Array.isArray(params)) {
            return new Set(
                params.filter((param) => param?.type === 5).map((param) => param.paramName?.trim() || '')
            );
        }
    } catch {
        // 无效的配置由上下游参数面板提示。
    }
    return new Set();
}

interface ITaskParamsService {
    /**
     * 根据 sql 匹配系统参数和自定义参数
     */
    matchTaskParams: (sql: string, chainParams?: string) => IParamsProps[];
}

interface ITaskParamsStates {
    systemParams: IParamsProps[];
}

export default class TaskParamsService extends Component<ITaskParamsStates> implements ITaskParamsService {
    protected state: ITaskParamsStates;
    constructor() {
        super();
        this.state = {
            systemParams: [],
        };
        this.getSystemParams();
    }

    private getSystemParams = () => {
        api.getCustomParams().then((res) => {
            if (res.code === 1) {
                this.setState({
                    systemParams: res.data ?? [],
                });
            }
        });
    };

    public matchTaskParams = (sqlText: string, chainParams?: string) => {
        const inputNames = getChainInputNames(chainParams);
        const regx = /\$\{([.\w]+)\}/g;
        const data: IParamsProps[] = [];
        let res = null;
        while ((res = regx.exec(sqlText)) !== null) {
            const name = res[1];
            const sysParam = this.state.systemParams.find((item) => item.paramName === name);
            if (!sysParam && inputNames.has(name)) {
                continue;
            }
            const param: IParamsProps = {
                paramName: name,
                paramCommand: sysParam?.paramCommand ?? '',
                type: sysParam ? PARAMS_ENUM.SYSTEM : PARAMS_ENUM.CUSTOM,
            };
            // 去重
            const exist = data.find((item) => name === item.paramName);
            if (!exist) {
                data.push(param);
            }
        }
        return data;
    };

    public getTaskVariables = (task: IOfflineTaskProps & { value?: string }) => {
        let sqlText = '';
        switch (task.taskType) {
            case TASK_TYPE_ENUM.SYNC:
                // 需要从以下属性中解析出参数
                sqlText = `
                    ${task.sourceMap.where}
                    ${task.sourceMap.partition}
                    ${task.sourceMap.column?.map((col) => `${col.key || col.index}\n${col.value || ''}`).join('\n')}
                    ${task.sourceMap.path}
                    ${task.targetMap?.preSql || ''}
                    ${task.targetMap?.postSql || ''}
                    ${task.targetMap?.partition || ''}
                    ${task.targetMap?.fileName || ''}
                    ${task.targetMap?.path || ''}
                    `;
                break;
            default:
                sqlText = task.value || '';
                break;
        }
        const existing = task.taskVariables || [];
        return this.matchTaskParams(sqlText, task.chainParams).map(
            (param) => existing.find((item) => item.paramName === param.paramName && item.type === param.type) || param
        );
    };
}
