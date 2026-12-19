package com.deepcommerce.fapiao;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.fapiao.application.service.FapiaoService;
import com.deepcommerce.fapiao.domain.entity.Fapiao;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UfapiaoApplicationTests extends AbstractIntegrationTest {
    @Autowired FapiaoService fapiaos;
    @Autowired FapiaoMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledFapiaosBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO fapiaos(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE fapiaos");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE fapiaos")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM fapiaos WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void redFlushLinksTheOriginalAndNegatesTheExactAmountOnlyOnce() {
        var invoice = new Fapiao();
        invoice.setOrderNo("ORDER-1");
        invoice.setCustomerId("C1");
        invoice.setType("TEST");
        invoice.setTitle("Test");
        invoice.setAmount(new BigDecimal("123.45"));
        var saved = fapiaos.create(invoice);
        var id = saved.getId();
        assertThat(fapiaos.findByFapiaoNo(saved.getFapiaoNo()).getStatus()).isEqualTo("PENDING");
        assertThat(assertThrows(DcException.class, () -> fapiaos.redFlush(id, "early")).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        var patch = new Fapiao();
        patch.setTitle("Updated");
        patch.setItemsJson("[]");
        fapiaos.update(id, patch);
        fapiaos.issue(id, "TEST-001", "https://example.invalid/invoice");
        var issued = fapiaos.findById(id);
        assertThat(issued.getExternalSerialNo()).isEqualTo("TEST-001");
        assertThat(issued.getIssuedAt()).isNotNull();
        var red = fapiaos.redFlush(id, "test");
        var copy = fapiaos.findByFapiaoNo(red.getFapiaoNo());
        assertThat(copy.getOriginalFapiaoNo()).isEqualTo(saved.getFapiaoNo());
        assertThat(copy.getTitle()).isEqualTo("Updated");
        assertThat(copy.getAmount()).isEqualByComparingTo("-123.45");
        assertThat(copy.getCustomerId()).isEqualTo("C1");
        assertThat(copy.getRedFlushReason()).isEqualTo("test");
        assertThat(fapiaos.findById(id).getStatus()).isEqualTo("RED_FLUSHED");
        assertThat(assertThrows(DcException.class, () -> fapiaos.redFlush(id, "retry")).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        assertThat(fapiaos.findByOrderNo("ORDER-1")).hasSize(2);
    }
}
