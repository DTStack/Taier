package com.dtstack.taier.elector.core.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NodeUtil {

    private static final Logger LOGGER = LoggerFactory.getLogger(NodeUtil.class);

    public static String getNodeAddress(String heartNodePath) {
        try {
            // 路径格式示范: /dagschedulex/brokers/127.0.0.1:8090/heart
            String[] parts = heartNodePath.split("/");
            return parts.length >= 4 ? parts[3] : heartNodePath;
        } catch (Exception e) {
            LOGGER.error("从路径提取节点IP失败: {}", heartNodePath, e);
            return heartNodePath;
        }
    }
}
