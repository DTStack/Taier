package com.dtstack.taier.elector.common.dto.source;

import com.dtstack.taier.elector.common.source.ElectorSourceType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * @description  TODO
 * @author changlu
 * @date 2026/1/23 17:45
 */
@Data
@ToString
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class ZookeeperELectorDTO extends AbstractELectorDTO {

    private String zkNodeAddress;

    @Override
    public Integer getElectorSourceType() {
        return ElectorSourceType.Zookeeper.getVal();
    }
}
