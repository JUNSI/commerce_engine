package com.deepcommerce.detection;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.detection.application.service.RiskCheckService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UdetectionApplicationTests extends AbstractIntegrationTest {
    @Autowired RiskCheckService service;
    @Autowired JdbcTemplate db;
    @Autowired DetectionMigrationGuard guard;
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
            jdbc.execute("CREATE TABLE detection_rules (legacy_id INT PRIMARY KEY)");
            jdbc.update("INSERT INTO detection_rules VALUES (27)");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            assertThat(assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade)))
                    .hasMessageContaining("detection_rules");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM detection_rules", Integer.class)).isEqualTo(27);
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'risk_checks'")).isEmpty();
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);

            jdbc.execute("RENAME TABLE detection_rules TO archived_rules");
            jdbc.update("INSERT INTO detections (id, status) VALUES (5, 'INACTIVE')");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().pending()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT status FROM detections WHERE id=5", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM archived_rules", Integer.class)).isEqualTo(27);
        }
    }

    @Test
    void persistsRiskBoundariesAndMatchingOutboxDecisions() {
        var rule = service.createRule("Test threshold", "amount>1000", "BLOCK", 40, 1, true);
        assertThat(service.listRules(true)).hasSize(1);
        assertDecision("ORDER-1", 1000, 0, "PASS");
        assertDecision("ORDER-2", 1001, 40, "REVIEW");
        service.updateRule(rule.getId(), Map.of("score", 75));
        assertDecision("ORDER-3", 1001, 75, "REJECT");
        service.updateRule(rule.getId(), Map.of("active", false));
        assertDecision("ORDER-4", 1001, 0, "PASS");
        service.deleteRule(rule.getId());
        assertThat(assertThrows(DcException.class, () -> service.findById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }

    private void assertDecision(String order, int amount, int score, String decision) {
        var result = service.evaluate(Map.of("orderId", order, "customerId", "C1",
                "channel", "WEB", "amount", amount));
        var saved = service.findById(result.getId());
        assertThat(saved.getOrderId()).isEqualTo(order);
        assertThat(saved.getRiskScore()).isEqualTo(score);
        assertThat(saved.getDecision()).isEqualTo(decision);
        assertThat(db.queryForObject("""
                SELECT JSON_UNQUOTE(JSON_EXTRACT(payload, '$.decision')) FROM outbox_events
                WHERE aggregate_id=? AND event_type='detection.risk.evaluated.v1'
                  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.checkNo'))=?
                  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.orderId'))=?
                """, String.class, saved.getCheckNo(), saved.getCheckNo(), order)).isEqualTo(decision);
    }

    @Test
    void fingerprintUpdatesPreserveIdentityAndTrust() {
        var first = service.registerFingerprint("device-A", "agent1", "800x600");
        var updated = service.registerFingerprint("device-A", "agent2", "1024x768");
        assertThat(updated.getId()).isEqualTo(first.getId());
        assertThat(updated.getTrustLevel()).isEqualTo(first.getTrustLevel());
        assertThat(updated.getUserAgent()).isEqualTo("agent2");
        assertThat(updated.getScreenResolution()).isEqualTo("1024x768");
    }
}
