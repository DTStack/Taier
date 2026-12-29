package com.dtstack.taier.elector.common.exception;

/**
 * Elector插件加载异常
 * 用于SPI插件加载、类加载等底层失败场景
 *
 * @author dtstack
 */
public class ElectorLoaderException extends RuntimeException {

    public ElectorLoaderException(String message) {
        super(message);
    }

    public ElectorLoaderException(String message, Throwable cause) {
        super(message, cause);
    }

    public ElectorLoaderException(Throwable cause) {
        super(cause);
    }
}
