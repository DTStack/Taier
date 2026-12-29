package com.dtstack.taier.elector.core.exception;

/**
 * @description  心跳服务异常类
 * @author changlu
 * @date 2025/12/31 22:02
 */
public class HeartBeatException extends RuntimeException{

    private String message;

    /**
     * 空构造方法，避免反序列化问题
     */
    public HeartBeatException()
    {
    }

    public HeartBeatException(String message)  {
        this.message = message;
    }

    public HeartBeatException(String message, Throwable ex)
    {
        super(ex);
        this.message = message;
    }

    public String getMessage()
    {
        return message;
    }


}
