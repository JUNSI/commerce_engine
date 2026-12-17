package com.deepcommerce.payment;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PaymentMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @BeforeEach
    void cleanSchema() {
        flyway().clean();
    }

    @Test
    void migratesAnEmptyDatabaseAndCanRestartWithoutChangingRows() {
        var flyway = flyway();
        var guard = new PaymentMigrationGuard();

        guard.migrate(flyway);
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        assertThat(jdbc.queryForList("SELECT version, script FROM flyway_schema_history WHERE success = TRUE"))
                .extracting(row -> row.get("version") + ":" + row.get("script"))
                .containsExactly("1:V1__init.sql", "2:V2__outbox.sql",
                        "3:V3__platform_enhancements.sql", "4:V4__payment_entity_schema.sql");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class)).isZero();
        jdbc.update("INSERT INTO payments (payment_no, order_id, currency, status) "
                + "VALUES ('PMT-OLD', 91, 'CNY', 'CREATED')");

        guard.migrate(flyway());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments WHERE payment_no='PMT-OLD'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refunds", Integer.class)).isZero();
    }

    @Test
    void rejectsPaymentTablesWithoutMigrationHistory() {
        var dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        new JdbcTemplate(dataSource).execute("CREATE TABLE payments (id BIGINT PRIMARY KEY)");

        assertThatThrownBy(() -> new PaymentMigrationGuard().migrate(flyway(dataSource)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("without Flyway history");
    }

    @Test
    void rejectsUnknownAppliedVersionThreeWithoutChangingHistory() {
        var flyway = flyway();
        flyway.migrate();
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        jdbc.update("UPDATE flyway_schema_history SET script='V3__unknown.sql' WHERE version='3'");

        assertThatThrownBy(() -> new PaymentMigrationGuard().migrate(flyway()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown Payment V3");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='4'", Integer.class))
                .isZero();
    }

    private static Flyway flyway() {
        return flyway(new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
    }

    private static Flyway flyway(DriverManagerDataSource dataSource) {
        return Flyway.configure().dataSource(dataSource)
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .cleanDisabled(false)
                .load();
    }
}
