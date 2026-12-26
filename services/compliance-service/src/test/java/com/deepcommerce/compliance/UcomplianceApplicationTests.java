package com.deepcommerce.compliance;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UcomplianceApplicationTests extends AbstractIntegrationTest {
    @Autowired ComplianceCheckService service;
    @Autowired JdbcTemplate db;
    @Autowired ComplianceMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void upgradesV3ButRejectsUntrackedRuleTablesBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("3").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.execute("CREATE TABLE compliance_rules (legacy_id INT PRIMARY KEY)");
            jdbc.update("INSERT INTO compliance_rules VALUES (27)");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            assertThat(assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade)))
                    .hasMessageContaining("compliance_rules");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM compliance_rules", Integer.class)).isEqualTo(27);
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'compliance_checks'")).isEmpty();
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);

            jdbc.execute("RENAME TABLE compliance_rules TO archived_rules");
            jdbc.update("INSERT INTO compliances (id, status) VALUES (5, 'INACTIVE')");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().pending()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT status FROM compliances WHERE id=5", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM archived_rules", Integer.class)).isEqualTo(27);
        }
    }

    @Test
    void recordsBlockingRuleAndOutboxWithTheSameCheckNumber() {
        var rule = service.createRule("TEST-LIMIT", "QTY", "purchase_limit", "block", true);
        var check = service.check(Map.of("orderId", "ORDER-1", "customerId", "C1", "channel", "WEB",
                "items", java.util.List.of(Map.of("qty", 11))));
        var saved = service.findById(check.getId());
        assertThat(saved.getPassed()).isFalse();
        assertThat(saved.getRuleId()).isEqualTo(rule.getRuleCode());
        assertThat(saved.getRuleVersion()).isEqualTo(rule.getId().toString());
        assertThat(saved.getResultJson()).contains("TEST-LIMIT");
        assertThat(db.queryForObject("""
                SELECT JSON_UNQUOTE(JSON_EXTRACT(payload, '$.checkNo')) FROM outbox_events
                WHERE aggregate_id=? AND event_type='compliance.checked.v1'
                """, String.class, saved.getCheckNo())).isEqualTo(saved.getCheckNo());
        service.updateRule(rule.getId(), Map.of("active", false));
        assertThat(service.listRules("QTY", true)).isEmpty();
        assertThat(service.listRules("QTY", false)).hasSize(1);
        service.deleteRule(rule.getId());
        assertThat(assertThrows(DcException.class, () -> service.findById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }

    @Test
    void onlyUnexpiredBlacklistEntriesBlockIdentity() {
        service.addBlacklist("customer", "C2", "expired", LocalDateTime.now().minusDays(1));
        assertThat(service.identityCheck("C2", "CN")).containsEntry("passed", true);
        service.addBlacklist("customer", "C2", "active", LocalDateTime.now().plusDays(1));
        assertThat(service.listBlacklist("customer", "C2")).hasSize(2);
        assertThat(service.identityCheck("C2", "CN")).containsEntry("passed", false);
        assertThat(service.identityCheck("C3", "CN")).containsEntry("passed", true);
    }
}
