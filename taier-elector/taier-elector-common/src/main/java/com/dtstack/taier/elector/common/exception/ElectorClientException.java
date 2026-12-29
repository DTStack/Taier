package com.dtstack.taier.elector.common.exception;

/**
 * Elector客户端访问异常
 * 用于SPI插件加载失败、客户端初始化失败等场景
 *
 * @author dtstack
 */
public class ElectorClientException extends RuntimeException {

    public ElectorClientException(String message) {
        super(message);
    }

    public ElectorClientException(String message, Throwable cause) {
        super(message, cause);
    }

    public ElectorClientException(Throwable cause) {
        super(cause);
    }
}
