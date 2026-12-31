package com.gameneko.aigame.persistence;

import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** 共享模式使用独立的 MySQL 连接池，Spring Boot 据此装配 JdbcClient 和事务管理器。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "aigame.mode", havingValue = "SHARED")
public class SharedDatabaseConfiguration {
    /** 创建受 Spring 管理的连接池，缺少连接参数时拒绝启动。
     * @param url 不含凭据的 MySQL JDBC 地址，包含数据库名
     * @param username 应用数据库用户名
     * @param password 从运行环境注入的数据库密码
     */
    @Bean
    HikariDataSource dataSource(@Value("${spring.datasource.url:}") String url,
                                @Value("${spring.datasource.username:}") String username,
                                @Value("${spring.datasource.password:}") String password) {
        if (!url.startsWith("jdbc:mysql://") || username.isBlank() || password.isBlank()) {
            throw new IllegalStateException("SHARED 需要 MySQL 地址、用户名和密码，请检查 SPRING_DATASOURCE_*");
        }
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(url);
        pool.setUsername(username);
        pool.setPassword(password);
        pool.setMaximumPoolSize(8);
        pool.setMinimumIdle(1);
        pool.setConnectionTimeout(5000);
        pool.setValidationTimeout(2000);
        return pool;
    }

    /** 启动时校验并执行版本迁移，无法连接或脚本校验失败时终止启动。
     * @param dataSource 共享实例唯一的业务数据源
     */
    @Bean(initMethod = "migrate")
    Flyway flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration")
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .load();
    }
}
