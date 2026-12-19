package com.deepcommerce.inventory;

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
class InventoryMigrationGuardTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    private final InventoryMigrationGuard guard = new InventoryMigrationGuard();
    private final DriverManagerDataSource source =
            new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
    private final JdbcTemplate jdbc = new JdbcTemplate(source);

    @BeforeEach
    void resetContainerSchema() {
        Flyway.configure().dataSource(source).cleanDisabled(false).load().clean();
    }

    @Test
    void validatesStandaloneInventoryAndPlatformEntities() {
        guard.migrate(flyway());
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setPackagesToScan("com.deepcommerce.inventory", "com.deepcommerce.platform");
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

    @Test
    void migratesEmptySchemaAndRestartsWithExactHistory() {
        guard.migrate(flyway());
        guard.migrate(flyway());
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(version, ':', script) FROM flyway_schema_history
                WHERE success = TRUE ORDER BY installed_rank
                """, String.class)).containsExactly("1:V1__init.sql", "2:V2__outbox.sql",
                        "3:V3__platform_enhancements.sql", "4:V4__inventory_entity_schema.sql");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservations", Integer.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "2", "3"})
    void upgradesStockWithoutRekeyingChannelsOrChangingQuantities(String version) {
        migrateTo(version);
        jdbc.update("""
                INSERT INTO stock (id,sku_id,channel_id,quantity_available,quantity_reserved,version)
                VALUES (21,'sku-1','A',37,4,8), (22,'sku-1','B',19,2,7)
                """);
        if (!version.equals("1")) {
            jdbc.update("""
                    INSERT INTO outbox_events(aggregate_type,aggregate_id,event_type,payload)
                    VALUES ('inventory','sku-1','inventory.reserved.v1','{}')
                    """);
        }
        guard.migrate(flyway());
        guard.migrate(flyway());
        assertThat(jdbc.queryForList("""
                SELECT CONCAT_WS('/',id,sku_id,channel_id,available,reserved,confirmed,version)
                FROM stock ORDER BY id
                """, String.class)).containsExactly("21/sku-1/A/37/4/0/8", "22/sku-1/B/19/2/0/7");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_ownership", Integer.class)).isZero();
        if (!version.equals("1")) {
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM outbox_events WHERE aggregate_id='sku-1'
                    AND tenant_id IS NULL AND event_id IS NULL AND processed_at IS NULL
                    """, Integer.class)).isEqualTo(1);
        }
    }

    @Test
    void doesNotInferOrderNumbersOrAvailabilityFromLegacyReservations() {
        migrateTo("3");
        jdbc.update("""
                INSERT INTO reservation_log(reservation_id,sku_id,channel_id,quantity,status,source,order_id)
                VALUES ('legacy-1','sku-1','A',4,'ACTIVE','WEB',19)
                """);
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reservation_log");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation_log WHERE reservation_id='legacy-1' "
                + "AND order_id=19 AND quantity=4 AND status='ACTIVE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT MAX(installed_rank) FROM flyway_schema_history", Integer.class))
                .isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE flyway_schema_history SET script='V3__inventory_domain_tables.sql' WHERE version='3'",
            "UPDATE flyway_schema_history SET success=0 WHERE version='3'",
            "DELETE FROM flyway_schema_history WHERE version='2'",
            "CREATE TABLE reservations (id BIGINT PRIMARY KEY)",
            "CREATE TABLE inventory_ownership (id BIGINT PRIMARY KEY)",
            "DROP TABLE reservation_log"
    })
    void rejectsUnverifiedHistoryBeforeDdl(String change) {
        migrateTo("3");
        jdbc.execute(change);
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='4'", Integer.class))
                .isZero();
    }

    @Test
    void refusesExistingUnversionedStock() {
        jdbc.execute("CREATE TABLE stock (id BIGINT PRIMARY KEY)");
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("without Flyway history");
    }

    @Test
    void rejectsChecksumMismatch() {
        migrateTo("3");
        jdbc.update("UPDATE flyway_schema_history SET checksum=checksum+1 WHERE version='2'");
        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(FlywayValidateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)",
            "ALTER TABLE outbox_events ADD INDEX idx_outbox_lease (id)",
            "ALTER TABLE consumed_events ADD COLUMN aggregate_version BIGINT",
            "ALTER TABLE consumed_events ADD INDEX idx_inbox_aggregate (id)",
            "ALTER TABLE stock ADD COLUMN reserved INT",
            "ALTER TABLE stock ADD COLUMN warehouse_code VARCHAR(255)"
    })
    void rejectsPendingConflictsBeforeRenamingStock(String change) {
        migrateTo("3");
        jdbc.update("""
                INSERT INTO stock (id,sku_id,channel_id,quantity_available,quantity_reserved,version)
                VALUES (21,'sku-1','A',37,4,8), (22,'sku-1','B',19,2,7)
                """);
        jdbc.execute(change);
        var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        var stock = jdbc.queryForMap("SHOW CREATE TABLE stock");
        var outbox = jdbc.queryForMap("SHOW CREATE TABLE outbox_events");

        assertThatThrownBy(() -> guard.migrate(flyway())).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForMap("SHOW CREATE TABLE stock")).isEqualTo(stock);
        assertThat(jdbc.queryForMap("SHOW CREATE TABLE outbox_events")).isEqualTo(outbox);
        assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForList("SHOW TABLES LIKE 'reservations'")).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT CONCAT_WS('/',id,sku_id,channel_id,quantity_available,quantity_reserved,version)
                FROM stock ORDER BY id
                """, String.class)).containsExactly("21/sku-1/A/37/4/8", "22/sku-1/B/19/2/7");
    }

    private Flyway flyway() {
        return Flyway.configure().dataSource(source).baselineOnMigrate(false).load();
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(source).target(version).load().migrate();
    }
}
