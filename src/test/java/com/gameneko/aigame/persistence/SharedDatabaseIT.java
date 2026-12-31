package com.gameneko.aigame.persistence;

import com.gameneko.aigame.application.AccountService;
import com.gameneko.aigame.application.AccountService.Identity;
import com.gameneko.aigame.application.GameRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 手动指定该类时启动一次性 MySQL，验证迁移、事务和重建应用上下文后的数据。 */
class SharedDatabaseIT {
    /** 两次启动复用同一个测试库，确认首版迁移只执行一次。 */
    @Test
    void migrateAndReopen() {
        try (MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4")) {
            mysql.withUrlParam("sslMode", "REQUIRED");
            mysql.start();
            ApplicationContextRunner context = new ApplicationContextRunner()
                    .withUserConfiguration(SharedDatabaseConfiguration.class)
                    .withConfiguration(AutoConfigurations.of(FlywayAutoConfiguration.class,
                            JdbcTemplateAutoConfiguration.class, JdbcClientAutoConfiguration.class,
                            DataSourceTransactionManagerAutoConfiguration.class))
                    .withPropertyValues("aigame.mode=SHARED", "spring.datasource.url=" + mysql.getJdbcUrl(),
                            "spring.datasource.username=" + mysql.getUsername(),
                            "spring.datasource.password=" + mysql.getPassword());
            String id = UUID.randomUUID().toString();
            context.run(app -> {
                assertThat(app).hasNotFailed();
                JdbcClient jdbc = app.getBean(JdbcClient.class);
                insert(jdbc, id, "player");
                assertThatThrownBy(() -> insert(jdbc, UUID.randomUUID().toString(), "PLAYER"))
                        .isInstanceOf(DuplicateKeyException.class);
                TransactionTemplate transaction = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                transaction.executeWithoutResult(status -> {
                    insert(jdbc, UUID.randomUUID().toString(), "rollback");
                    status.setRollbackOnly();
                });
            });
            context.run(app -> {
                assertThat(app).hasNotFailed();
                JdbcClient jdbc = app.getBean(JdbcClient.class);
                assertThat(jdbc.sql("SELECT user_id FROM player_account").query(String.class).single()).isEqualTo(id);
                assertThat(jdbc.sql("SELECT status FROM player_account").query(String.class).single())
                        .isEqualTo("ACTIVE");
                assertThat(jdbc.sql("SELECT COUNT(*) FROM flyway_schema_history WHERE version IN ('1','2','3','4') AND success = 1")
                        .query(Integer.class).single()).isEqualTo(4);
                checkAccount(jdbc, new TransactionTemplate(app.getBean(PlatformTransactionManager.class)));
            });
        }
    }

    /** 校验用户名边界、重复注册、改密与停用。
     * @param jdbc 已迁移的测试数据库
     * @param transaction 测试事务模板
     */
    private static void checkAccount(JdbcClient jdbc, TransactionTemplate transaction) {
        AccountService accounts = new AccountService(jdbc, transaction);
        String password = "my_test_secret";
        String replacement = "other_test_secret";
        for (String invalid : new String[]{"", "a1", "a-b", " a", "中", "a.b", "a".repeat(65)}) {
            assertThatThrownBy(() -> accounts.register(invalid, password, password, true))
                    .isInstanceOf(GameRequestException.class);
        }
        accounts.register("Test_User", password, password, true);
        assertThatThrownBy(() -> accounts.register("test_user", replacement, replacement, true))
                .isInstanceOf(GameRequestException.class);
        Identity first = accounts.login("TEST_USER", password);
        assertThat(first.username()).isEqualTo("Test_User");
        accounts.change(first, password, replacement, replacement);
        assertThat(accounts.valid(first)).isFalse();
        Identity second = accounts.login("Test_User", replacement);
        assertThat(second.id()).isEqualTo(first.id());
        jdbc.sql("UPDATE player_account SET status='DISABLED' WHERE user_id=?").param(first.id().toString()).update();
        assertThat(accounts.valid(second)).isFalse();
        assertThatThrownBy(() -> accounts.login("Test_User", replacement)).isInstanceOf(GameRequestException.class);
    }

    /** 直接检查数据库约束。
     * @param jdbc 测试数据库
     * @param id 测试账号标识
     * @param username 测试用户名
     */
    private static void insert(JdbcClient jdbc, String id, String username) {
        jdbc.sql("INSERT INTO player_account (user_id, username, password_hash) VALUES (?, ?, ?)")
                .params(id, username, "not-a-login-credential").update();
    }
}
