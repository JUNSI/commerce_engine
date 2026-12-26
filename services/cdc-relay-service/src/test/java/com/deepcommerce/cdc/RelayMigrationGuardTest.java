package com.deepcommerce.cdc;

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
class RelayMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final RelayMigrationGuard guard = new RelayMigrationGuard("order_db");
    private Flyway upgrade;
    private JdbcTemplate db;

    @BeforeEach
    void setup() {
        var config = Flyway.configure().dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        config.cleanDisabled(false).load().clean();
        upgrade = Flyway.configure().dataSource(config.getDataSource()).locations("classpath:db/relay").load();
        db = new JdbcTemplate(config.getDataSource());
    }

    @Test
    void rejectsCapturedDatabaseAndSchemaOverridesBeforeCreatingHistory() {
        String database = db.queryForObject("SELECT DATABASE()", String.class);
        assertThatThrownBy(() -> new RelayMigrationGuard(database).migrate(upgrade))
                .hasMessageContaining("dedicated schema");
        var override = Flyway.configure().dataSource(upgrade.getConfiguration().getDataSource())
                .schemas("order_db").load();
        assertThatThrownBy(() -> guard.migrate(override)).hasMessageContaining("dedicated schema");
        var shared = Flyway.configure().dataSource(upgrade.getConfiguration().getDataSource()).load();
        assertThatThrownBy(() -> guard.migrate(shared)).hasMessageContaining("migration location");
        assertThat(db.queryForList("SHOW TABLES")).isEmpty();
    }

    @Test
    void neverAdoptsAnUntrackedDatabase() {
        db.execute("CREATE TABLE orders (id BIGINT PRIMARY KEY)");
        db.update("INSERT INTO orders VALUES (77)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unexpected relay tables");
        assertThat(db.queryForList("SHOW TABLES")).hasSize(1);
        assertThat(db.queryForObject("SELECT id FROM orders", Long.class)).isEqualTo(77L);
    }

    @Test
    void preservesConsumedEventAndRejectsUnknownHistory() {
        guard.migrate(upgrade);
        db.update("""
                INSERT INTO consumed_events(event_id,event_type,handler_name,tenant_id)
                VALUES ('evt1','test','handler','t1')
                """);
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(upgrade.info().applied()).hasSize(1);
        assertThat(upgrade.info().current().getScript()).isEqualTo("V1__relay_events.sql");
        assertThat(db.queryForObject("SELECT tenant_id FROM consumed_events WHERE event_id='evt1'", String.class))
                .isEqualTo("t1");
        db.update("UPDATE flyway_schema_history SET script='unknown.sql' WHERE version='1'");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown relay migration history");
    }
}
