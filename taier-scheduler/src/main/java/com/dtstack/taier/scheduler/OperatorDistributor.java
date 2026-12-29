package com.dtstack.taier.scheduler;

import com.dtstack.taier.common.enums.EJobClientType;
import com.dtstack.taier.common.exception.DtCenterDefException;
import org.springframework.stereotype.Component;

@Component
public class OperatorDistributor {

    private final WorkerOperator workerOperator;
    private final DataSourceXOperator dataSourceXOperator;

    public OperatorDistributor(WorkerOperator workerOperator, DataSourceXOperator dataSourceXOperator) {
        this.workerOperator = workerOperator;
        this.dataSourceXOperator = dataSourceXOperator;
    }

    public TaskOperator getOperator(Integer taskType) {
        switch (EJobClientType.getJobClientTypeByTask(taskType)) {
            case DATASOURCE_PLUGIN:
                return dataSourceXOperator;
            case WORKER_PLUGIN:
                return workerOperator;
            default:
                throw new DtCenterDefException(String.format("task type [%s] is not support.", taskType));
        }
    }
}
