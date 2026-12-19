package com.deepcommerce.payment;

import java.util.Map;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PaymentMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    private final PaymentMigrationGuard guard = new PaymentMigrationGuard();
    private final DriverManagerDataSource source =
            new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
    private final JdbcTemplate jdbc = new JdbcTemplate(source);

    @BeforeEach
    void resetContainerSchema() {
        Flyway.configure().dataSource(source).cleanDisabled(false).load().clean();
    }

    @Test
    void migratesAnEmptyDatabaseAndCanRestartWithoutChangingRows() {
        guard.migrate(flyway());
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(version, ':', script) FROM flyway_schema_history
                WHERE success = TRUE ORDER BY installed_rank
                """, String.class)).containsExactly("1:V1__init.sql", "2:V2__outbox.sql",
                        "3:V3__platform_enhancements.sql", "4:V4__payment_entity_schema.sql",
                        "5:V5__payment_order_commands.sql");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class)).isZero();
        jdbc.update("INSERT INTO payments (payment_no, order_id, currency, status) "
                + "VALUES ('PMT-OLD', 91, 'CNY', 'CREATED')");
        guard.migrate(flyway());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE payment_no='PMT-OLD'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refunds", Integer.class)).isZero();
    }

    @Test
    void preservesV4RowsAndDoesNotImportLegacyPaymentsIntoTheCommandLedger() {
        migrateTo("4");
        jdbc.update("INSERT INTO payments (payment_no, order_id, order_no, currency, status) "
                + "VALUES ('LEGACY-18', 19, 'O19', 'CNY', 'CREATED')");
        guard.migrate(flyway());
        guard.migrate(flyway());
        assertThat(jdbc.queryForObject("SELECT order_id FROM payments WHERE payment_no='LEGACY-18'", Long.class))
                .isEqualTo(19L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_order_commands", Integer.class)).isZero();
    }

    @Test
    void validatesStandalonePaymentAndPlatformEntities() {
        guard.migrate(flyway());
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setPackagesToScan("com.deepcommerce.payment", "com.deepcommerce.platform");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            assertThat(factory.getObject()).isNotNull();
        } finally {
            factory.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "3"})
    void upgradesLegacyRowsWithoutInventingIdentities(String version) {
        migrateTo(version);
        jdbc.update("""
                INSERT INTO payments (id, payment_no, order_id, amount, currency, status, idempotency_key)
                VALUES (17, 'PM-17', 91, 123.45, 'CNY', 'CREATED', 'legacy-key')
                """);
        jdbc.update("""
                INSERT INTO payment_transactions (payment_id, sub_no, txn_type, amount, status)
                VALUES (17, 'SUB-01', 'CAPTURE', 123.45, NULL)
                """);
        jdbc.update("""
                INSERT INTO outbox_events (aggregate_type, aggregate_id, event_type, payload)
                VALUES ('Payment', '17', 'legacy', '{}')
                """);
        jdbc.update("INSERT INTO consumed_events (event_id, event_type, handler_name) VALUES ('ev1','legacy','handler')");
        if ("3".equals(version)) {
            jdbc.update("""
                    INSERT INTO idempotency_records (idempotency_key, request_fingerprint, expires_at)
                    VALUES ('legacy-key', 'fingerprint', CURRENT_TIMESTAMP + INTERVAL 1 DAY)
                    """);
        }
        guard.migrate(flyway());
        guard.migrate(flyway());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payments p JOIN payment_transactions t ON p.id = t.payment_id
                WHERE p.id = 17 AND p.payment_no = 'PM-17' AND p.order_id = 91 AND p.order_no IS NULL
                AND p.amount = 123.45 AND p.currency = 'CNY' AND p.idempotency_key = 'legacy-key'
                AND t.sub_no = 'SUB-01' AND t.txn_type = 'CAPTURE' AND t.amount = 123.45
                AND t.status IS NULL AND t.tx_no IS NULL AND t.type IS NULL
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events WHERE aggregate_id='17' AND payload='{}'
                AND event_id IS NULL AND tenant_id IS NULL
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM consumed_events WHERE event_id='ev1' AND tenant_id IS NULL
                """, Integer.class)).isEqualTo(1);
        if ("3".equals(version)) {
            assertThat(jdbc.queryForObject("SELECT request_fingerprint FROM idempotency_records "
                    + "WHERE idempotency_key='legacy-key'", String.class)).isEqualTo("fingerprint");
        }
        jdbc.update("""
                INSERT INTO payment_transactions (payment_id, tx_no, type, status)
                VALUES (17, 'TX-01', 'CAPTURE', 'CREATED')
                """);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO payment_transactions (payment_id, tx_no, type, status)
                VALUES (17, 'TX-01', 'CAPTURE', 'CREATED')
                """)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void rejectsPaymentTablesWithoutMigrationHistory() {
        jdbc.execute("CREATE TABLE payments (id BIGINT PRIMARY KEY)");
        assertThatThrownBy(() -> guard.migrate(flyway()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("without Flyway history");
    }

    @Test
    void rejectsUnknownAppliedVersionThreeWithoutChangingHistory() {
        migrateTo("3");
        jdbc.update("UPDATE flyway_schema_history SET script='V3__unknown.sql' WHERE version='3'");
        assertThatThrownBy(() -> guard.migrate(flyway()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown Payment V3");
        assertThat(jdbc.queryForObject("SELECT script FROM flyway_schema_history WHERE version='3'", String.class))
                .isEqualTo("V3__unknown.sql");
        assertNoV4();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE flyway_schema_history SET success=0 WHERE version='3'",
            "UPDATE flyway_schema_history SET version='99' WHERE version='3'",
            "DELETE FROM flyway_schema_history WHERE version='2'",
            "DELETE FROM flyway_schema_history",
            "CREATE TABLE refunds (id BIGINT PRIMARY KEY)",
            "CREATE TABLE payment_order_commands (id BIGINT PRIMARY KEY)",
            "DROP TABLE payment_transactions"
    })
    void rejectsUnprovenHistoryBeforeChangingPaymentTables(String drift) {
        migrateTo("3");
        jdbc.execute(drift);
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class);
        assertNoV4();
    }

    @Test
    void rejectsChangedChecksumBeforeV4() {
        migrateTo("3");
        jdbc.update("UPDATE flyway_schema_history SET checksum=0 WHERE version='3'");
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(FlywayValidateException.class);
        assertNoV4();
    }

    private void assertNoV4() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='4'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE()
                AND table_name='payments' AND column_name='order_no'
                """, Integer.class)).isZero();
    }

    private void migrateTo(String target) {
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target(target).load().migrate();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)",
            "ALTER TABLE outbox_events ADD INDEX idx_outbox_lease (id)",
            "ALTER TABLE consumed_events ADD COLUMN aggregate_version BIGINT",
            "ALTER TABLE consumed_events ADD INDEX idx_inbox_aggregate (id)",
            "ALTER TABLE payment_transactions ADD COLUMN tx_no VARCHAR(64)",
            "ALTER TABLE payment_transactions ADD INDEX uk_payment_transaction_no (id)",
            "ALTER TABLE payment_transactions ADD CONSTRAINT chk_transaction_identity CHECK (payment_id > 0)",
            "ALTER TABLE payments ADD COLUMN order_no VARCHAR(255)"
    })
    void rejectsPendingConflictsBeforeChangingLegacyPayments(String change) {
        migrateTo("3");
        jdbc.update("""
                INSERT INTO payments(id,payment_no,order_id,amount,currency,status,version)
                VALUES (17,'PM-17',91,123.45,'CNY','CREATED',6)
                """);
        jdbc.update("""
                INSERT INTO payment_transactions(payment_id,sub_no,txn_type,amount)
                VALUES (17,'SUB-01','CAPTURE',123.45)
                """);
        jdbc.execute(change);
        var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        var payments = jdbc.queryForMap("SHOW CREATE TABLE payments");
        var transactions = jdbc.queryForMap("SHOW CREATE TABLE payment_transactions");

        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForMap("SHOW CREATE TABLE payments")).isEqualTo(payments);
        assertThat(jdbc.queryForMap("SHOW CREATE TABLE payment_transactions")).isEqualTo(transactions);
        assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForList("SHOW TABLES LIKE 'refunds'")).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payments p JOIN payment_transactions t ON p.id=t.payment_id
                WHERE p.payment_no='PM-17' AND p.currency='CNY' AND p.amount=123.45 AND p.version=6
                AND t.sub_no='SUB-01' AND t.txn_type='CAPTURE' AND t.amount=123.45
                """, Integer.class)).isOne();
    }

    private Flyway flyway() {
        return Flyway.configure().dataSource(source).locations("classpath:db/migration").baselineOnMigrate(false).load();
    }
}
