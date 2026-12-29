package com.dtstack.taier.elector.common.dto.source;

import com.alibaba.fastjson.JSON;
import com.dtstack.taier.elector.common.exception.ElectorClientException;
import com.dtstack.taier.elector.common.util.PublicUtil;

import java.io.IOException;
import java.util.Properties;

/**
 * 主从选举配置接口
 * 定义选举配置的基本属性和转换方法
 *
 * @author dtstack
 */
public interface IElectorSource {

    /**
     * 获取数据源类型
     *
     * @return 数据源类型
     */
    Integer getElectorSourceType();

    /**
     * 将配置转换为Properties对象
     * 用于传递给插件的init方法
     *
     * @return Properties对象
     */
    default Properties toProperties(){
        // 参考：enginePlugin逻辑中会将json字符串转换为Properties传递给插件的init方法
        // PublicUtil.jsonStrToPropertiesWithOutNull(pluginInfo);
        String pluginInfo = JSON.toJSONString(this);
        try {
            return PublicUtil.jsonStrToObjectWithOutNull(pluginInfo, Properties.class);
        } catch (IOException e) {
            throw new ElectorClientException(String.format("class: %s toProperties error, val: %s", this.getClass().getName(), this), e);
        }
    }
}
