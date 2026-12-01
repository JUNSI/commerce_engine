package com.deepcommerce.common.persistence.flyway;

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

/** Order fixture acceptance evidence requires execution on real MySQL, never H2. */
@Testcontainers
class CanonicalOrderMigrationTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("canonical_order_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDisposableDatabase() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String table : tables()) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
    }

    @Test
    void emptyInitializationAndRepeatKeepOneOwnerAndBothMigrations() {
        migrate();
        assertEquals("order-service", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        var before = snapshot();
        migrate();
        assertEquals(before, snapshot());
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency)"
                + " VALUES(55,'NEW-FIXTURE','WEB','DRAFT',12.34,'CNY')");
        jdbc.update("INSERT INTO order_idempotency(biz_key,order_id,order_no,request_hash)"
                + " VALUES('new-request',55,'NEW-FIXTURE','fixture-hash')");
        assertNotNull(jdbc.queryForObject("SELECT id FROM order_idempotency WHERE biz_key='new-request'", Long.class));
        migrate();
        assertEquals("fixture-hash", jdbc.queryForObject("SELECT request_hash FROM order_idempotency", String.class));
    }

    @Test
    void legacyUpgradePreservesEveryOrderItemMoneyReferenceAndHistoryRow() {
        legacyAndSeed();
        var orders = jdbc.queryForList("SELECT * FROM orders ORDER BY id");
        var items = jdbc.queryForList("SELECT * FROM order_items ORDER BY id");
        var associations = moneyAndAssociations();
        var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
        migrate();
        assertEquals(orders, jdbc.queryForList("SELECT * FROM orders ORDER BY id"));
        assertEquals(items, jdbc.queryForList("SELECT * FROM order_items ORDER BY id"));
        assertEquals(associations, moneyAndAssociations());
        assertEquals(history, jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank"));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        migrate();
        assertEquals(orders, jdbc.queryForList("SELECT * FROM orders ORDER BY id"));
        assertEquals(items, jdbc.queryForList("SELECT * FROM order_items ORDER BY id"));
        assertEquals(associations, moneyAndAssociations());
    }

    @Test
    void nonemptyHistoricalIdempotencyRequiresAnExplicitReplayMapping() {
        legacyAndSeed();
        jdbc.update("INSERT INTO order_idempotency(biz_key,order_id,created_at) VALUES('legacy-request',101,'2026-01-01 00:00:00.123')");
        assertRejectedWithoutChange();
    }

    @Test
    void orphanOrderItemIsRejectedWithoutInventingItsParent() {
        legacyAndSeed();
        jdbc.update("UPDATE order_items SET order_id=999999 WHERE id=11");
        assertRejectedWithoutChange();
    }

    @Test
    void missingLineCurrencyIsRejectedWithoutCopyingAnAssumedValue() {
        legacyAndSeed();
        jdbc.update("UPDATE order_items SET currency=NULL WHERE id=11");
        assertRejectedWithoutChange();
    }

    @Test
    void ambiguousLegacyCurrencyRepresentationIsRejected() {
        legacyAndSeed();
        jdbc.update("UPDATE orders SET currency='cny' WHERE id=101");
        assertRejectedWithoutChange();
    }

    @Test
    void sameHistoryWithUnexpectedMonetaryTypeIsRejected() {
        legacyAndSeed();
        jdbc.execute("ALTER TABLE orders MODIFY total_amount DECIMAL(19,3) NOT NULL");
        assertRejectedWithoutChange();
    }

    @Test
    void prefixUniqueOrderNumberIndexIsNotAcceptedAsFullUniqueness() {
        legacyAndSeed();
        jdbc.update("UPDATE orders SET order_no=CASE id WHEN 101 THEN 'FIRST-101' ELSE 'OTHER-202' END");
        jdbc.execute("ALTER TABLE orders DROP INDEX uk_order_no,ADD UNIQUE KEY uk_order_no(order_no(5))");
        assertRejectedWithoutChange();
    }

    @Test
    void emptyCanonicalHistoryBeforeAdoptionMarkerCannotBypassBaseline() {
        legacyAndSeed();
        canonical().baseline();
        jdbc.update("DELETE FROM ce_schema_history");
        assertRejectedWithoutChange();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void recognizedAdoptionMarkerWithoutV1CanResumeForOrderOwner() {
        legacyAndSeed();
        var associations = moneyAndAssociations();
        canonical().baseline();
        migrate();
        assertEquals(associations, moneyAndAssociations());
    }

    private void legacyAndSeed() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/legacy-reference/order-service").load().migrate();
        assertEquals(CanonicalMigrationManifest.ORDER_V1_CHECKSUM,
                jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='1'", Integer.class));
        jdbc.update("INSERT INTO orders(id,order_no,channel,status,total_amount,currency,customer_external_id,oms_id,version,created_at,updated_at) VALUES"
                + "(101,'LEGACY-101','WEB','CONFIRMED',1234.56,'CNY','CRM-CLIENT-1','OMS-ORDER-101',7,'2026-01-01 00:00:00.123','2026-01-02 00:00:00.456'),"
                + "(202,'LEGACY-202','POS','DRAFT',0.01,'CNY','CRM-CLIENT-2','OMS-ORDER-202',3,'2026-02-01 00:00:00.123','2026-02-02 00:00:00.456')");
        jdbc.update("INSERT INTO order_items(id,order_id,line_id,sku_id,qty,price_snapshot,line_total,currency,stock_hold_id,version,created_at,updated_at) VALUES"
                + "(11,101,1,'SKU-A',2,617.28,1234.56,'CNY','OMS-HOLD-11',9,'2026-01-01 00:00:00.123','2026-01-02 00:00:00.456'),"
                + "(22,202,1,'SKU-B',1,0.01,0.01,'CNY','OMS-HOLD-22',5,'2026-02-01 00:00:00.123','2026-02-02 00:00:00.456')");
    }

    private List<Map<String, Object>> moneyAndAssociations() {
        return jdbc.queryForList("SELECT o.id,o.order_no,o.total_amount,o.currency,o.customer_external_id,o.oms_id,"
                + "i.id AS item_id,i.order_id,i.stock_hold_id,i.qty,i.price_snapshot,i.line_total,i.currency AS item_currency"
                + " FROM orders o JOIN order_items i ON i.order_id=o.id ORDER BY o.id,i.id");
    }

    private Flyway canonical() {
        var config = Flyway.configure().dataSource(dataSource);
        CanonicalMigrationManifest.configure(config, "order-service");
        return config.load();
    }

    private void migrate() { new CanonicalMigrationStrategy("order-service").migrate(canonical()); }
    private List<String> tables() { return jdbc.queryForList("SHOW TABLES", String.class).stream().sorted().toList(); }

    private void assertRejectedWithoutChange() {
        var beforeTables = tables();
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, this::migrate);
        assertTrue(failure.getMessage().startsWith("Canonical migration refused:"));
        assertEquals(beforeTables, tables());
        assertEquals(before, snapshot());
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        var result = new java.util.TreeMap<String, List<Map<String, Object>>>();
        for (String table : tables()) result.put(table, jdbc.queryForList("SELECT * FROM `" + table.replace("`", "``") + "`"));
        return result;
    }
}
