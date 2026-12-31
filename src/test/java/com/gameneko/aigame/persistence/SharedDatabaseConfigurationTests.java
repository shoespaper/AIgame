package com.gameneko.aigame.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 离线核对模式选择和连接参数，不访问真实数据库。 */
class SharedDatabaseConfigurationTests {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(SharedDatabaseConfiguration.class);

    /** 默认和显式单人模式均不应创建数据库连接池或执行迁移。 */
    @Test
    void localModeDoesNotOpenDatabase() {
        context.run(app -> assertThat(app).hasNotFailed().doesNotHaveBean(DataSource.class)
                .doesNotHaveBean(Flyway.class));
        context.withPropertyValues("aigame.mode=LOCAL", "spring.datasource.url=jdbc:mysql://unused/aigame")
                .run(app -> assertThat(app).hasNotFailed().doesNotHaveBean(DataSource.class)
                        .doesNotHaveBean(Flyway.class));
    }

    /** 缺少密码和使用其他数据库协议均应在尝试连接前报错。 */
    @Test
    void sharedModeRejectsIncompleteSettings() {
        ApplicationContextRunner shared = context.withPropertyValues("aigame.mode=SHARED",
                "spring.datasource.username=aigame");
        shared.withPropertyValues("spring.datasource.url=jdbc:mysql://unused/aigame", "spring.datasource.password=")
                .run(app -> assertThat(app.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasStackTraceContaining("SPRING_DATASOURCE_*"));
        shared.withPropertyValues("spring.datasource.url=jdbc:h2:mem:unused", "spring.datasource.password=test")
                .run(app -> assertThat(app.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasStackTraceContaining("SPRING_DATASOURCE_*"));
    }
}
