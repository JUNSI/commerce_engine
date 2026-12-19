package com.deepcommerce.notification;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.notification.application.service.NotificationService;
import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import com.deepcommerce.notification.application.service.NotificationTemplateService;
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
class UnotificationApplicationTests extends AbstractIntegrationTest {
    @Autowired NotificationService notifications;
    @Autowired NotificationTemplateService templates;
    @Autowired NotificationMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledNotificationsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO notifications(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE notifications");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE notifications")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM notifications WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void rendersAndPersistsDeliveryReceipts() {
        var template = new NotificationTemplate();
        template.setTemplateCode("TEST-ORDER");
        template.setSubject("Order");
        template.setContent("Order ${number}");
        template.setActive(true);
        template.setChannel("EMAIL");
        var templateId = templates.create(template).getId();
        assertThat(templates.render(templateId, Map.of("number", "A$1"))).isEqualTo("Order A$1");
        var message = notifications.create("EMAIL", "test@example.invalid", "TEST-ORDER",
                "C1", "A1", Map.of("number", "A1"));
        var id = message.getId();
        assertThat(notifications.findByNotificationNo(message.getNotificationNo()).getContent()).isEqualTo("Order A1");
        assertThat(assertThrows(DcException.class, () -> notifications.resend(id)).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        notifications.markSent(id, "external-1");
        notifications.markDelivered(id);
        notifications.markRead(id);
        var current = notifications.findById(id);
        assertThat(current.getStatus()).isEqualTo("DELIVERED");
        assertThat(current.getExternalMessageId()).isEqualTo("external-1");
        assertThat(current.getSentAt()).isNotNull();
        assertThat(current.getDeliveredAt()).isNotNull();
        assertThat(current.getReadAt()).isNotNull();
    }

    @Test
    void limitsTheSameChannelAndRecipientWithoutPersistingARejectedMessage() {
        for (int i = 0; i < 3; i++) {
            notifications.create("EMAIL", "limit@example.invalid", null, "C2", "A2", Map.of());
        }
        assertThat(assertThrows(DcException.class, () ->
                notifications.create("EMAIL", "limit@example.invalid", null, "C2", "A2", Map.of()))
                .getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST);
        assertThat(notifications.findByOrderNo("A2")).hasSize(3);
        notifications.create("EMAIL", "other@example.invalid", null, "C2", "A2", Map.of());
        assertThat(notifications.findByOrderNo("A2")).hasSize(4);
    }

    @Test
    void exhaustedRetriesAndManualResendHaveDistinctRecords() {
        var original = notifications.create("EMAIL", "retry@example.invalid", null, "C3", "A3", Map.of());
        for (int i = 1; i <= 3; i++) {
            var failed = notifications.recordFailure(original.getId(), "test failure");
            assertThat(failed.getRetryCount()).isEqualTo(i);
            assertThat(failed.getStatus()).isEqualTo(i == 3 ? "DEAD" : "FAILED");
        }
        var resent = notifications.resend(original.getId());
        assertThat(resent.getNotificationNo()).isNotEqualTo(original.getNotificationNo());
        assertThat(resent.getRetryCount()).isZero();
        assertThat(resent.getStatus()).isEqualTo("QUEUED");
        assertThat(notifications.findById(original.getId()).getStatus()).isEqualTo("DEAD");
        assertThat(notifications.findByOrderNo("A3")).hasSize(2);
    }
}
