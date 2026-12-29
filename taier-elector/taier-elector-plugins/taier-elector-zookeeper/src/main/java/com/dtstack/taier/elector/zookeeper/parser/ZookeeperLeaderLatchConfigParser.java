package com.dtstack.taier.elector.zookeeper.parser;

import com.dtstack.taier.elector.common.constant.ElectorConstant;
import com.dtstack.taier.elector.common.dto.source.ZookeeperELectorDTO;
import com.dtstack.taier.elector.common.util.PublicUtil;

import java.io.IOException;
import java.util.Properties;

/**
 * @description  mysql配置项解析器
 * @author changlu
 * @date 2026/2/20 14:58
 */
public class ZookeeperLeaderLatchConfigParser {

    /**
     * 解析到mysql leader latch的配置项
     * @param properties Properties
     * @return MysqlLeaderLatchConfig
     */
    public static ZookeeperELectorDTO parseLeaderLatchConfig(Properties properties) throws IOException {
        // 获取到特定数据源内容信息
        String electorSource = properties.getProperty(ElectorConstant.LEADER_LATCH_CONFIG_ELECTOR_SOURCE_NAME);
        ZookeeperELectorDTO zookeeperELectorDTO = PublicUtil.jsonStrToObject(
                electorSource, ZookeeperELectorDTO.class);
        return zookeeperELectorDTO;
    }

}
