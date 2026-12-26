package com.deepcommerce.auth;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
class AuthForwarderApplicationTests extends AbstractIntegrationTest {
    @Autowired Flyway flyway;
    @Autowired AuthForwarderMigrationGuard guard;
    @Autowired JdbcTemplate jdbc;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("4");
        jdbc.update("INSERT INTO `auth-forwarders` (id, status) VALUES (8, 'ACTIVE')");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM `auth-forwarders` WHERE id=8", String.class))
                .isEqualTo("ACTIVE");
    }

    @Test
    void rejectsUnexpectedHistoryAndConflictingV3BeforeUpgrading() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("3").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var db = new JdbcTemplate(config.getDataSource());
            db.update("INSERT INTO `auth-forwarders` (id, status) VALUES (31, 'ACTIVE')");
            db.update("UPDATE flyway_schema_history SET script='unknown.sql' WHERE version='1'");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown Auth Forwarder V1");
            db.update("UPDATE flyway_schema_history SET script='V1__init.sql' WHERE version='1'");
            db.execute("ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)");
            var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var inbox = db.queryForMap("SHOW CREATE TABLE consumed_events");
            assertThatThrownBy(() -> guard.migrate(upgrade)).isInstanceOf(IllegalStateException.class);
            assertThat(db.queryForMap("SHOW CREATE TABLE consumed_events")).isEqualTo(inbox);
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            db.execute("ALTER TABLE outbox_events DROP COLUMN lease_token");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().pending()).isEmpty();
            assertThat(db.queryForObject("SELECT status FROM `auth-forwarders` WHERE id=31", String.class))
                    .isEqualTo("ACTIVE");
        }
    }
}
