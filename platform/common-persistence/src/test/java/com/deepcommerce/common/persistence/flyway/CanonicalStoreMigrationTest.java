package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.common.persistence.flyway.CanonicalMigrationManifest;
import com.deepcommerce.common.persistence.flyway.CanonicalMigrationStrategy;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL evidence for one bounded owner, not a full P0-01 acceptance suite. */
@Testcontainers
class CanonicalStoreMigrationTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("canonical_store_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDisposableContainerDatabase() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String table : tables()) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
    }

    @Test
    void emptyInitializationAndRepeatedMigration() {
        migrate();
        assertEquals("store-service", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        assertFalse(tables().contains("flyway_schema_history"));
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        jdbc.update("INSERT INTO stores(id,status,name) VALUES(41,'ACTIVE','existing fixture')");
        migrate();
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank"));
        assertEquals("existing fixture", jdbc.queryForObject("SELECT name FROM stores WHERE id=41", String.class));
    }

    @Test
    void exactLegacyV1UpgradePreservesAllRowsAndOriginalHistory() {
        legacyV1();
        jdbc.update("INSERT INTO stores(id,status,created_at,updated_at) VALUES"
                + " (7,'ACTIVE','2026-01-02 03:04:05.123','2026-01-03 04:05:06.456'),"
                + " (29,'INACTIVE','2026-02-03 03:04:05.123','2026-02-04 04:05:06.456')");
        var rows = jdbc.queryForList("SELECT id,status,created_at,updated_at FROM stores ORDER BY id");
        var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        migrate();
        assertEquals(rows, jdbc.queryForList("SELECT id,status,created_at,updated_at FROM stores ORDER BY id"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank"));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        migrate();
        assertEquals(rows, jdbc.queryForList("SELECT id,status,created_at,updated_at FROM stores ORDER BY id"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank"));
    }

    @Test
    void interruptedAdoptionAfterVerifiedVersionZeroCanResume() {
        legacyV1();
        canonical().baseline(); // Simulates a crash after the guarded adoption marker, before V1.
        migrate();
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void crashAfterHistoryCreationBeforeAdoptionMarkerFailsClosed() {
        legacyV1();
        canonical().baseline();
        // Disposable fixture reproduces the schema after create-history but before marker insertion.
        jdbc.update("DELETE FROM ce_schema_history");
        assertRejectedWithoutChange();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void unknownLegacyChecksumDoesNotCreateCanonicalHistoryOrChangeData() {
        legacyV1();
        jdbc.update("UPDATE flyway_schema_history SET checksum=1234");
        assertRejectedWithoutChange();
    }

    @Test
    void failedLegacyMigrationIsNotRepaired() {
        legacyV1();
        jdbc.update("UPDATE flyway_schema_history SET success=0");
        assertRejectedWithoutChange();
    }

    @Test
    void legacyBaselineMarkerIsNotTreatedAsSupportedSQL() {
        legacyV1();
        jdbc.update("UPDATE flyway_schema_history SET type='BASELINE',checksum=NULL");
        assertRejectedWithoutChange();
    }

    @Test
    void unknownLegacyVersionIsRejected() {
        legacyV1();
        jdbc.update("UPDATE flyway_schema_history SET version='2'");
        assertRejectedWithoutChange();
    }

    @Test
    void matchingHistoryWithUnexpectedColumnIsRejected() {
        legacyV1();
        jdbc.execute("ALTER TABLE stores ADD COLUMN unexpected_data VARCHAR(20)");
        assertRejectedWithoutChange();
    }

    @Test
    void nonemptySchemaWithoutHistoryIsRejected() {
        jdbc.execute("CREATE TABLE customer_data(id BIGINT PRIMARY KEY,amount DECIMAL(18,2))");
        jdbc.update("INSERT INTO customer_data VALUES(5,123.45)");
        assertRejectedWithoutChange();
        assertEquals("123.45", jdbc.queryForObject("SELECT amount FROM customer_data", java.math.BigDecimal.class).toPlainString());
    }

    @Test
    void unrelatedTableAlongsideRecognizedLegacyHistoryIsRejected() {
        legacyV1();
        jdbc.execute("CREATE TABLE another_owner_data(id BIGINT PRIMARY KEY)");
        assertRejectedWithoutChange();
    }

    @Test
    void failedCanonicalMigrationIsNotRetriedOrRepaired() {
        migrate();
        jdbc.update("UPDATE ce_schema_history SET success=0");
        assertRejectedWithoutChange();
    }

    @Test
    void changedCanonicalChecksumIsRejectedByFlywayValidation() {
        migrate();
        jdbc.update("UPDATE ce_schema_history SET checksum=1234");
        assertRejectedWithoutChange();
    }

    @Test
    void canonicalOwnerMismatchIsRejected() {
        migrate();
        jdbc.update("UPDATE ce_schema_owner SET owner='payment-service'");
        assertRejectedWithoutChange();
    }

    @Test
    void partialDDLAfterAdoptionMarkerDoesNotResumeBlindly() {
        legacyV1();
        canonical().baseline();
        jdbc.execute("CREATE TABLE ce_schema_owner(singleton_id TINYINT PRIMARY KEY,owner VARCHAR(64))");
        assertRejectedWithoutChange();
    }

    @Test
    void canonicalFutureVersionCannotBeIgnored() {
        migrate();
        jdbc.update("UPDATE ce_schema_history SET version='999'");
        assertRejectedWithoutChange();
    }

    @Test
    void originalHistoryMustRemainAfterCanonicalAdoption() {
        legacyV1();
        migrate();
        jdbc.execute("DROP TABLE flyway_schema_history");
        assertRejectedWithoutChange();
    }

    @Test
    void unexpectedCanonicalTableIsRejected() {
        migrate();
        jdbc.execute("CREATE TABLE another_owner_data(id BIGINT PRIMARY KEY)");
        assertRejectedWithoutChange();
    }

    @Test
    void matchingLegacyColumnsWithUnrecognizedTriggerAreRejected() {
        legacyV1();
        // Seed an imported/DBA-created object through the disposable container's administrator.
        // The migration preflight still runs as the original database-scoped test user.
        var fixtureAdmin = new JdbcTemplate(new DriverManagerDataSource(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword()));
        fixtureAdmin.execute("CREATE TRIGGER unknown_store_trigger BEFORE INSERT ON stores FOR EACH ROW SET NEW.status='ALTERED'");
        assertRejectedWithoutChange();
    }

    @Test
    void unsupportedOwnerAndUnsafeConfigurationFailBeforeDDL() {
        assertThrows(IllegalArgumentException.class, () -> new CanonicalMigrationStrategy("payment-service"));
        var config = Flyway.configure().dataSource(dataSource);
        CanonicalMigrationManifest.configure(config, "store-service");
        config.baselineOnMigrate(true);
        assertThrows(IllegalStateException.class, () -> strategy().migrate(config.load()));
        assertTrue(tables().isEmpty());
    }

    private void legacyV1() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/legacy-reference/store-service").load().migrate();
        assertEquals(CanonicalMigrationManifest.STORE_V1_CHECKSUM,
                jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='1'", Integer.class));
    }

    private Flyway canonical() {
        var config = Flyway.configure().dataSource(dataSource);
        CanonicalMigrationManifest.configure(config, "store-service");
        return config.load();
    }

    private CanonicalMigrationStrategy strategy() { return new CanonicalMigrationStrategy("store-service"); }
    private void migrate() { strategy().migrate(canonical()); }
    private List<String> tables() { return jdbc.queryForList("SHOW TABLES", String.class).stream().sorted().toList(); }

    private void assertRejectedWithoutChange() {
        List<String> beforeTables = tables();
        var before = snapshot();
        assertThrows(RuntimeException.class, this::migrate);
        assertEquals(beforeTables, tables());
        assertEquals(before, snapshot());
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        var result = new java.util.TreeMap<String, List<Map<String, Object>>>();
        for (String table : tables()) result.put(table, jdbc.queryForList("SELECT * FROM `" + table.replace("`", "``") + "`"));
        return result;
    }

}
