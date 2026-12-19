package com.deepcommerce.subscription;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.subscription.application.service.SubscriptionService;
import com.deepcommerce.subscription.domain.entity.Subscription;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UsubscriptionApplicationTests extends AbstractIntegrationTest {
    @Autowired SubscriptionService subscriptions;
    @Autowired SubscriptionMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledSubscriptionsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO subscriptions(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE subscriptions");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE subscriptions")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM subscriptions WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void billingWindowAndPauseLimitSurviveReload() {
        var start = LocalDateTime.of(2028, 1, 31, 10, 30);
        var due = LocalDateTime.of(2028, 2, 29, 10, 30);
        var plan = new Subscription();
        plan.setCustomerId("TEST-C");
        plan.setPlanCode("TEST");
        plan.setPlanName("Test");
        plan.setBillingCycle("monthly");
        plan.setAmount(new BigDecimal("15.25"));
        plan.setMaxPauses(1);
        plan.setStartedAt(start);
        var saved = subscriptions.create(plan);
        var id = saved.getId();
        var read = subscriptions.findBySubscriptionNo(saved.getSubscriptionNo());
        assertThat(read.getAmount()).isEqualByComparingTo("15.25");
        assertThat(read.getNextBillingAt()).isEqualTo(due);
        assertThat(subscriptions.findDueForBilling(due.minusSeconds(1))).isEmpty();
        assertThat(subscriptions.findDueForBilling(due)).extracting(Subscription::getId).containsExactly(id);
        subscriptions.pause(id, due.plusDays(1));
        assertThat(subscriptions.findDueForBilling(due)).isEmpty();
        subscriptions.resume(id);
        assertThat(assertThrows(DcException.class, () -> subscriptions.pause(id, due.plusDays(2))).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        var active = subscriptions.findById(id);
        assertThat(active.getPauseCount()).isOne();
        assertThat(active.getStatus()).isEqualTo("ACTIVE");
        assertThat(active.getPausedUntil()).isNull();
        subscriptions.renew(id);
        assertThat(subscriptions.findById(id).getNextBillingAt()).isEqualTo(due.plusMonths(1));
        subscriptions.cancel(id, "test");
        assertThat(subscriptions.findById(id).getCancelReason()).isEqualTo("test");
        assertThat(subscriptions.findDueForBilling(due.plusMonths(2))).isEmpty();
    }
}
