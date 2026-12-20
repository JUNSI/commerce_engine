package com.deepcommerce.retaildocument;

import com.deepcommerce.retaildocument.application.service.RetailDocumentService;
import com.deepcommerce.retaildocument.domain.entity.RetailDocument;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
class RetailDocumentPersistenceTest extends AbstractIntegrationTest {
    @Autowired RetailDocumentService service;
    @Autowired RetailDocumentMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void freshSchemaIsRepeatable() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void documentNumberAmountAndPrintHistorySurviveVoiding() {
        var row = new RetailDocument();
        row.setDocumentType("RECEIPT");
        row.setOrderNo("ORD-31");
        row.setCustomerId("TEST-C");
        row.setTotalAmount(new java.math.BigDecimal("145.67"));
        row.setCurrency("CNY");
        var saved = service.create(row);
        assertThat(saved.getDocumentNo()).startsWith("DOC");
        var id = saved.getId();
        service.recordPrint(id);
        service.recordPrint(id);
        service.recordEmail(id);
        service.voidDocument(id, "test correction");
        var result = service.findByDocumentNo(saved.getDocumentNo());
        assertThat(result.getId()).isEqualTo(id);
        assertThat(result.getVersion()).isGreaterThan(saved.getVersion());
        assertThat(result.getCurrency()).isEqualTo("CNY");
        assertThat(result.getTotalAmount()).isEqualByComparingTo("145.67");
        assertThat(result.getPrintCount()).isEqualTo(2);
        assertThat(result.getPrintedAt()).isNotNull();
        assertThat(result.getEmailedAt()).isNotNull();
        assertThat(result.getStatus()).isEqualTo("VOIDED");
        assertThat(result.getVoidReason()).isEqualTo("test correction");
        assertThat(service.findByOrderNo("ORD-31")).extracting("id").containsExactly(id);
        assertThatThrownBy(() -> service.findByDocumentNo("unknown")).isInstanceOf(DcException.class);
    }

    @Test
    void requiresReconciliationBeforeChangingLegacyRecordsOrEvents() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("3").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var db = new JdbcTemplate(config.getDataSource());
            db.update("INSERT INTO `retail-documents`(id, status) VALUES(17, 'ACTIVE')");
            var history = db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var schema = db.queryForMap("SHOW CREATE TABLE `retail-documents`");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("reconciliation");
            assertThat(db.queryForObject("SELECT status FROM `retail-documents` WHERE id=17", String.class)).isEqualTo("ACTIVE");
            assertThat(db.queryForMap("SHOW CREATE TABLE `retail-documents`")).isEqualTo(schema);
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);

            db.update("DELETE FROM `retail-documents` WHERE id=17");
            db.execute("ALTER TABLE outbox_events ADD COLUMN lease_token VARCHAR(64)");
            assertThatThrownBy(() -> guard.migrate(upgrade)).hasMessageContaining("outbox_events");
            assertThat(db.queryForList("SHOW COLUMNS FROM `retail-documents` LIKE 'version'")).isEmpty();
            assertThat(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            db.execute("ALTER TABLE outbox_events DROP COLUMN lease_token");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("5");
            assertThat(db.queryForList("SHOW COLUMNS FROM `retail-documents` LIKE 'version'")).hasSize(1);
        }
    }
}
