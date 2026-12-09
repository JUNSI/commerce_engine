package com.deepcommerce.common.persistence.flyway;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Schema-only production-map entrypoint: no callback, merchant, governance CRUD or PSP activation. */
@Testcontainers
class PaymentMigrationCompositionTest {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("payment_composer_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDisposableCatalog() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS refund_ownership");
        jdbc.execute("DROP TABLE IF EXISTS payment_ownership");
        for (String table : tables()) jdbc.execute("DROP TABLE `" + table.replace("`", "``") + "`");
    }

    @Test
    void completePaymentSchemaUsesOneOwnerAndOnlySelectedPhysicalTables() {
        var manifest = new ApplicationMigrationManifest();
        assertTrue(manifest.missingMigrationModules("payment").isEmpty());
        assertDoesNotThrow(() -> manifest.requireRuntimeReady("payment"));
        migrate();
        assertEquals("payment", jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class));
        assertEquals("application", jdbc.queryForObject("SELECT scope FROM ce_schema_owner", String.class));
        assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
        assertTrue(tables().containsAll(List.of("payments", "refunds", "payment_rules", "reconciliation_records", "message_audits")));
        assertFalse(tables().stream().anyMatch(t -> List.of("field_mappings", "reconciliation_tasks", "discrepancies", "orders").contains(t)));
        var before = snapshot();
        migrate();
        assertEquals(before, snapshot());
    }

    @Test
    void auditStepPreservesPaymentRefundMoneyAndHistoryPrefix() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/ce-application/payment")
                .table("ce_schema_history").target("2")
                .placeholders(Map.of("ce_application_owner", "payment", "ce_schema_scope", "application")).load().migrate();
        jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status,idempotency_key,version) VALUES(101,'PAY-FIXTURE',1234.56,'CNY','PENDING','COMMAND-FIXTURE',11)");
        jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status,version) VALUES(102,101,'REFUND-FIXTURE',12.34,'CNY','PENDING',7)");
        var payments = jdbc.queryForList("SELECT * FROM payments");
        var refunds = jdbc.queryForList("SELECT * FROM refunds");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");
        migrate();
        assertEquals(payments, jdbc.queryForList("SELECT * FROM payments"));
        assertEquals(refunds, jdbc.queryForList("SELECT * FROM refunds"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE version IN ('1','2') ORDER BY installed_rank"));
        assertEquals(new BigDecimal("1234.56"), jdbc.queryForObject("SELECT amount FROM payments WHERE id=101", BigDecimal.class));
        assertEquals(101L, jdbc.queryForObject("SELECT payment_id FROM refunds WHERE id=102", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM message_audits", Integer.class));
    }

    @Test
    void legacyCatalogIsRefusedWithoutCreatingApplicationHistory() {
        jdbc.execute("CREATE TABLE legacy_payment_source(id BIGINT PRIMARY KEY,amount DECIMAL(18,2))");
        jdbc.update("INSERT INTO legacy_payment_source VALUES(41,1234.56)");
        var beforeTables = tables();
        var before = snapshot();
        assertThrows(IllegalStateException.class, this::migrate);
        assertEquals(beforeTables, tables());
        assertEquals(before, snapshot());
    }

    @Test
    void ownershipStepPreservesPaymentAndRefundHistoryWithoutInferringMerchants() {
        var composer = new ApplicationMigrationComposer();
        var prepared = composer.prepare("payment", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("3").load().migrate();
        jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status) "
                + "VALUES(601,'HISTORICAL-PAYMENT',119.95,'CNY','PAID')");
        jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status) "
                + "VALUES(602,601,'HISTORICAL-REFUND',22.10,'CNY','PENDING')");
        var before = snapshot();
        var history = before.remove("ce_schema_history");

        migrate();
        for (var table : before.entrySet()) {
            assertEquals(table.getValue(), jdbc.queryForList("SELECT * FROM `" + table.getKey() + "`"), table.getKey());
        }
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=3 ORDER BY installed_rank"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM payment_ownership", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM refund_ownership", Integer.class));
        assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class));
    }

    @Test
    void existingRefundsKeepMoneyMerchantAndOriginalTenantThroughTheNumberUpgrade() {
        var composer = new ApplicationMigrationComposer();
        var prepared = composer.prepare("payment", dataSource);
        Flyway.configure().configuration(prepared.getConfiguration()).target("5").load().migrate();
        jdbc.update("INSERT INTO payments(id,payment_no,amount,currency,status) "
                + "VALUES(601,'SCOPED-OLD-PAY',119.95,'CNY','PAID')");
        jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status) "
                + "VALUES(602,601,'SCOPED-OLD-REFUND',22.10,'CNY','PENDING')");
        jdbc.update("INSERT INTO payment_ownership VALUES(601,'tenant-a','maison','market','seller','original-merchant',0)");
        jdbc.update("INSERT INTO refund_ownership VALUES(602,601,0)");
        var oldPayment = jdbc.queryForMap("SELECT * FROM payments WHERE id=601");
        var oldRefund = jdbc.queryForMap("SELECT * FROM refunds WHERE id=602");
        var history = jdbc.queryForList("SELECT * FROM ce_schema_history ORDER BY installed_rank");

        migrate();
        assertEquals(oldPayment, jdbc.queryForMap("SELECT * FROM payments WHERE id=601"));
        assertEquals(oldRefund, jdbc.queryForMap("SELECT * FROM refunds WHERE id=602"));
        assertEquals(history, jdbc.queryForList("SELECT * FROM ce_schema_history WHERE CAST(version AS UNSIGNED)<=5 ORDER BY installed_rank"));
        assertEquals("SCOPED-OLD-PAY", jdbc.queryForObject("SELECT payment_no FROM payment_ownership WHERE payment_id=601", String.class));
        assertEquals("original-merchant", jdbc.queryForObject("SELECT merchant_id FROM payment_ownership WHERE payment_id=601", String.class));
        assertEquals("SCOPED-OLD-REFUND", jdbc.queryForObject("SELECT refund_no FROM refund_ownership WHERE refund_id=602", String.class));
        assertEquals("tenant-a", jdbc.queryForObject("SELECT tenant_id FROM refund_ownership WHERE refund_id=602", String.class));
        var invalid = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE refund_ownership SET tenant_id='tenant-b' WHERE refund_id=602"));
        assertTrue(invalid.getMessage().contains("fk_refund_ownership_original_payment_tenant"));
    }

    @Test
    void mismatchedApplicationOwnerCannotWritePaymentCatalog() {
        migrate();
        jdbc.update("UPDATE ce_schema_owner SET owner='commerce'");
        var before = snapshot();
        var failure = assertThrows(IllegalStateException.class, this::migrate);
        assertTrue(failure.getMessage().contains("owner/scope mismatch"));
        assertEquals(before, snapshot());
    }

    @Test
    void unknownFutureHistoryIsNotIgnoredOrRepaired() {
        migrate();
        jdbc.update("UPDATE ce_schema_history SET version='99' WHERE version='3'");
        var before = snapshot();
        assertThrows(IllegalStateException.class, this::migrate);
        assertEquals(before, snapshot());
    }

    private void migrate() { new ApplicationMigrationComposer().migrate("payment", dataSource); }
    private List<String> tables() { return jdbc.queryForList("SHOW TABLES", String.class).stream().sorted().toList(); }
    private Map<String, List<Map<String, Object>>> snapshot() {
        var result = new java.util.TreeMap<String, List<Map<String, Object>>>();
        for (String table : tables()) result.put(table, jdbc.queryForList("SELECT * FROM `" + table.replace("`", "``") + "`"));
        return result;
    }
}
