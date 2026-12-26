package com.deepcommerce.saga;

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
class SagaMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final SagaMigrationGuard guard = new SagaMigrationGuard();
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
    void upgradesFractionalVersionAndPreservesDryRunAndStepStateOnRestart() {
        migrateTo("3.1");
        guard.migrate(upgrade);
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("10");
        db.update("""
                INSERT INTO saga_instances(id,saga_type,saga_key,status,dry_run,total_steps,payload,context)
                VALUES (1,'test','k','COMPLETED',TRUE,1,'{}','{}')
                """);
        db.update("""
                INSERT INTO saga_steps(saga_instance_id,step_name,step_index,status,compensated,error_message)
                VALUES (1,'test',0,'COMPLETED',TRUE,REPEAT('a',2000))
                """);
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM saga_instances i JOIN saga_steps s ON i.id=s.saga_instance_id
                WHERE i.dry_run AND s.compensated AND CHAR_LENGTH(s.error_message)=2000
                  AND i.version=0 AND s.version=0
                """, Integer.class)).isOne();
    }

    @Test
    void preservesCompatibleDeployedRegistryOnly() throws Exception {
        migrateTo("5");
        try (var stream = getClass().getResourceAsStream("/db/migration/V6__saga_definitions.sql")) {
            db.execute(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        db.update("INSERT INTO saga_definitions(saga_type,yaml_content,version) VALUES ('S1','steps: []',7)");
        db.execute("ALTER TABLE saga_definitions MODIFY yaml_content VARCHAR(32) NOT NULL");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("saga_definitions");
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("5");
        db.execute("ALTER TABLE saga_definitions MODIFY yaml_content TEXT NOT NULL");
        guard.migrate(upgrade);
        assertThat(db.queryForObject("""
                SELECT version FROM saga_definitions WHERE saga_type='S1' AND yaml_content='steps: []'
                """, Integer.class)).isEqualTo(7);
    }

    @Test
    void refusesToGuessLegacyExecutionStateBeforePlatformDdl() {
        migrateTo("6");
        db.update("INSERT INTO saga_instances(saga_type,saga_key,status) VALUES ('test','k','RUNNING')");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
        assertThat(db.queryForList("SHOW TABLES LIKE 'idempotency_records'")).isEmpty();
        assertThat(db.queryForObject("SELECT status FROM saga_instances", String.class)).isEqualTo("RUNNING");
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("6");
    }

    @Test
    void rejectsLateColumnAndIndexCollisionsBeforeAnyUpgrade() {
        migrateTo("2");
        db.execute("ALTER TABLE saga_steps ADD COLUMN fallback_action VARCHAR(512)");
        var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("saga_steps");
        db.execute("ALTER TABLE saga_steps DROP COLUMN fallback_action");
        db.execute("ALTER TABLE outbox_events ADD INDEX idx_outbox_lease (id)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("idx_outbox_lease");
        assertThat(db.queryForList("SHOW COLUMNS FROM saga_steps LIKE 'step_timeout'")).isEmpty();
        assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
    }
}
