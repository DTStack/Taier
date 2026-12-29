package com.dtstack.taier.elector.common.source;

/**
 * @description  数据源枚举类型
 * @author changlu
 * @date 2026/1/23 17:52
 */
public enum ElectorSourceType {

    Zookeeper(1, "zookeeper", "zookeeper"),
    MySQL(2, "mysql", "mysql");

    private final int val;

    private final String name;

    private final String pluginName;

    ElectorSourceType(int val, String name, String pluginName) {
        this.val = val;
        this.name = name;
        this.pluginName = pluginName;
    }

    public int getVal() {
        return val;
    }

    public String getName() {
        return name;
    }

    public String getPluginName() {
        return pluginName;
    }

    /**
     * 根据数据源类型值获取对应的DataSourceType枚举
     *
     * @param val 数据源类型值
     * @return DataSourceType枚举
     */
    public static ElectorSourceType getSourceType(Integer val) {
        if (val == null) {
            throw new IllegalArgumentException("DataSource type value cannot be null");
        }
        for (ElectorSourceType type : values()) {
            if (type.val == val) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown data source type: " + val);
    }

    /**
     * 根据名称（不区分大小写）获取对应的 ElectorSourceType
     *
     * @param name 数据源名称，如 "zookeeper"、"mysql"
     * @return ElectorSourceType 枚举
     * @throws IllegalArgumentException 如果找不到匹配的枚举
     */
    public static ElectorSourceType fromName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Elector source name cannot be null or empty");
        }
        String normalizedName = name.toLowerCase().trim();
        for (ElectorSourceType type : values()) {
            if (type.name.equalsIgnoreCase(normalizedName) ||
                    type.pluginName.equalsIgnoreCase(normalizedName)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown elector source type: " + name);
    }

    /**
     * 获取数据源类型的整数值
     *
     * @return 类型值
     */
    public Integer getTypeCode() {
        return val;
    }
}
