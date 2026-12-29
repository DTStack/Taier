package com.dtstack.taier.elector.common.util;

/**
 * @description  常用工具类
 * @author changlu
 * @date 2026/2/1 13:06
 */
public class CommonUtil {

    public static <T> T getOrDefault(T value, T defaultValue){
        return value != null? value : defaultValue;
    }

}
