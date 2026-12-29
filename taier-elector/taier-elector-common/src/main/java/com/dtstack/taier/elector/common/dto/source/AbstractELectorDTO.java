package com.dtstack.taier.elector.common.dto.source;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * 抽象选举配置基类
 *
 * @author changlu
 * @date 2026/1/23 17:41
 */
@Data
@ToString
@SuperBuilder
@AllArgsConstructor
public abstract class AbstractELectorDTO implements IElectorSource {

}
