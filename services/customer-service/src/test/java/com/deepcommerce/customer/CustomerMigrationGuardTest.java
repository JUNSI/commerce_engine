package com.deepcommerce.customer;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CustomerMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private final CustomerMigrationGuard guard = new CustomerMigrationGuard();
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
    void upgradesPlatformV3AndEnforcesCustomerAndPiiConstraintsAcrossRestarts() {
        migrateTo("3");
        guard.migrate(upgrade);
        db.update("INSERT INTO customers(id,customer_no,phone_hash) VALUES (1,'C1','hash1')");
        db.update("INSERT INTO customer_pii_records(customer_id,customer_no) VALUES (1,'C1')");
        guard.migrate(upgrade);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(db.queryForObject("SELECT customer_no FROM customers WHERE version=0", String.class)).isEqualTo("C1");
        assertThatThrownBy(() -> db.update("INSERT INTO customers(customer_no) VALUES ('C1')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO customers(customer_no,phone_hash) VALUES ('C2','hash1')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO customer_pii_records(customer_id,customer_no) VALUES (1,'C1')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO customer_addresses(customer_id) VALUES (99)"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(db.queryForObject("""
                SELECT index_type FROM information_schema.statistics WHERE table_schema=DATABASE()
                AND table_name='customers' AND index_name='idx_name_pinyin'
                """, String.class)).isEqualTo("FULLTEXT");
    }

    @Test
    void rejectsLegacyCustomerRowsAndLateIndexCollisionsBeforeOutboxDdl() {
        migrateTo("1");
        db.update("INSERT INTO customers(id) VALUES (77)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
        assertThat(db.queryForObject("SELECT id FROM customers", Long.class)).isEqualTo(77L);
        db.execute("CREATE INDEX idx_name_pinyin ON customers(id)");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("idx_name_pinyin");
        assertThat(db.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("1");
    }

    @Test
    void refusesAlternateV3AndForeignKeyNameCollisionBeforeCustomerDdl() {
        migrateTo("3");
        db.update("UPDATE flyway_schema_history SET script='V3__customer_pii_columns.sql' WHERE version='3'");
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("Unknown Customer V3");
        db.update("UPDATE flyway_schema_history SET script='V3__platform_enhancements.sql' WHERE version='3'");
        db.execute("""
                CREATE TABLE legacy_address(customer_id BIGINT, CONSTRAINT fk_customer_addresses_customer
                    FOREIGN KEY (customer_id) REFERENCES customers(id))
                """);
        assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("foreign key");
        assertThat(db.queryForList("SHOW COLUMNS FROM customers LIKE 'customer_no'")).isEmpty();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("3");
    }
}
