package com.dtstack.taier.elector.common.source;

/**
 * @description  数据源类型
 * @author changlu
 * @date 2026/2/20 09:49
 */
public enum DataBaseType {
    MySql("mysql", "com.mysql.jdbc.Driver");

    private String typeName;
    private String driverClassName;
    private String testSql;

    DataBaseType(String typeName, String driverClassName) {
        this.typeName = typeName;
        this.driverClassName = driverClassName;
    }

    DataBaseType(String typeName, String driverClassName, String testSql) {
        this.typeName = typeName;
        this.driverClassName = driverClassName;
        this.testSql = testSql;
    }


    public String getDriverClassName() {
        return this.driverClassName;
    }

    public String getTestSql() {
        return testSql;
    }

    public String getTypeName() {
        return typeName;
    }
}
