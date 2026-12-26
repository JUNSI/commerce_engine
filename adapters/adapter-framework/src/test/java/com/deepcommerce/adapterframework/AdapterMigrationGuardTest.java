package com.deepcommerce.adapterframework;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class AdapterMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final AdapterMigrationGuard guard = new AdapterMigrationGuard();
    private Flyway upgrade;
    private JdbcTemplate db;

    @BeforeEach
    void setup() {
        var config = Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        config.cleanDisabled(false).load().clean();
        upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
        db = new JdbcTemplate(config.getDataSource());
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(upgrade.getConfiguration().getDataSource()).target(version).load().migrate();
    }

    @Test
    void preservesOriginalAuditAndOutboxAcrossUpgradeAndRestart() {
        migrateTo("2");
        db.update("""
                INSERT INTO message_audits(vendor,direction,biz_key,payload) VALUES ('fixture','IN','a','{}')
                """);
        db.update("""
                INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload)
                VALUES ('test','a','fixture','{}')
                """);
        guard.migrate(upgrade);
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(db.queryForObject("SELECT biz_key FROM message_audits", String.class)).isEqualTo("a");
        assertThat(db.queryForObject("SELECT aggregate_id FROM outbox_events", String.class)).isEqualTo("a");
        assertThat(db.queryForList("SELECT * FROM field_mappings")).isEmpty();
    }

    @Test
    void rejectsLateTableAndIndexDriftBeforeAlteringEvents() {
        migrateTo("2");
        db.execute("CREATE TABLE reconciliation_tasks (id BIGINT PRIMARY KEY)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation_tasks");
        db.execute("DROP TABLE reconciliation_tasks");
        db.execute("CREATE INDEX idx_outbox_lease ON outbox_events(id)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("idx_outbox_lease");
        assertThat(db.queryForList("SHOW TABLES LIKE 'idempotency_records'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("2");
    }

    @Test
    void refusesSchemaRedirectionAndUntrackedDatabases() {
        var redirected = Flyway.configure().dataSource(upgrade.getConfiguration().getDataSource())
                .schemas("commerce_engine").load();
        assertThatThrownBy(() -> guard.migrate(redirected)).hasMessageContaining("dedicated database");
        db.execute("CREATE TABLE orders (id BIGINT PRIMARY KEY)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Untracked");
        assertThat(db.queryForList("SHOW TABLES")).hasSize(1);
    }
}
