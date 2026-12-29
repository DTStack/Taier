package com.dtstack.taier.elector.common.dto.source;

import com.dtstack.taier.elector.common.source.ElectorSourceType;
import lombok.*;
import lombok.experimental.SuperBuilder;


@ToString
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class MysqlElectorDTO extends RdbmsELectorDTO {
    /**
     * 选举相关配置
     */
    private String tableName = "leader_election";

    @Override
    public Integer getElectorSourceType() {
        return ElectorSourceType.MySQL.getTypeCode();
    }

    public String getTableName() {
        return tableName;
    }
}
