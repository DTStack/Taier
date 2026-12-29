package com.dtstack.taier.elector.common.dto.source;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;


@ToString
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public abstract class RdbmsELectorDTO extends AbstractELectorDTO {

    /**
     * 数据库地址
     */
    protected String url;

    /**
     * 用户名
     */
    protected String username;

    /**
     * 密码
     */
    protected String password;

    /**
     * 选举源类型
     */
    protected Integer electorSourceType;

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    public Integer getElectorSourceType() {
        return electorSourceType;
    }

    public void setElectorSourceType(Integer electorSourceType) {
        this.electorSourceType = electorSourceType;
    }
}
