package com.dtstack.taier.elector.mysql.util;

import com.dtstack.taier.elector.common.dto.source.MysqlElectorDTO;
import com.dtstack.taier.elector.common.source.DataBaseType;
import com.dtstack.taier.elector.mysql.dao.JdbcMysqlLeaderLatchRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @description  mysql 持久层工厂类
 * @author changlu
 * @date 2026/2/18 15:32
 */
public class MysqlRepositoryFactory {

    private static AtomicBoolean isFirstLoaded = new AtomicBoolean(true);

    /**
     * mysql repository 构建
     * @param mysqlElectorDTO MysqlElectorDTO
     * @return JdbcMysqlLeaderLatchRepository
     */
    public static JdbcMysqlLeaderLatchRepository buildMysqlRepository(MysqlElectorDTO mysqlElectorDTO) throws Exception {
        // 初始化驱动
        initDriver();

        // 构建repository
        String url = mysqlElectorDTO.getUrl();
        String username = mysqlElectorDTO.getUsername();
        String password = mysqlElectorDTO.getPassword();
        String tableName = mysqlElectorDTO.getTableName();
        JdbcMysqlLeaderLatchRepository repository =
                new JdbcMysqlLeaderLatchRepository(new DriverManagerDataSource(url, username, password), tableName);
        // Repository 在 init 阶段完成表准备，避免在 start 阶段重复执行建表逻辑
        repository.checkAndCreateTable();
        return repository;
    }

    public static void initDriver() throws ClassNotFoundException {
        if (!isFirstLoaded.get()) {
            return;
        }

        synchronized (MysqlRepositoryFactory.class) {
            if (isFirstLoaded.get()) {
                Class.forName(DataBaseType.MySql.getDriverClassName());
                isFirstLoaded.set(false);
            }
        }
    }

}
