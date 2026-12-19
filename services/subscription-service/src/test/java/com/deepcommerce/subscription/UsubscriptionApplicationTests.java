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

    @Test
    void invalidUpdatesCannotChangeTheScheduleAndOmittedCycleKeepsQuarterly() {
        var start = LocalDateTime.of(2031, 1, 31, 10, 0);
        var created = createPlan("quarterly", start);
        var id = created.getId();
        var due = start.plusMonths(3);
        assertThat(created.getNextBillingAt()).isEqualTo(due);
        for (String invalid : new String[]{" ", "weekly", "Monthly", "monthly "}) {
            var patch = new Subscription();
            patch.setBillingCycle(invalid);
            patch.setPlanName("must not persist");
            assertThat(assertThrows(DcException.class, () -> subscriptions.update(id, patch)).getErrorCode())
                    .isEqualTo(DcErrorCode.INVALID_REQUEST);
            var unchanged = subscriptions.findById(id);
            assertThat(unchanged.getPlanName()).isEqualTo("Test");
            assertThat(unchanged.getBillingCycle()).isEqualTo("quarterly");
            assertThat(unchanged.getNextBillingAt()).isEqualTo(due);
            assertThat(unchanged.getVersion()).isEqualTo(created.getVersion());
        }
        var patch = new Subscription();
        patch.setPlanName("Updated");
        assertThat(subscriptions.update(id, patch).getBillingCycle()).isEqualTo("quarterly");
        assertThat(subscriptions.renew(id).getNextBillingAt()).isEqualTo(due.plusMonths(3));
        patch.setBillingCycle("yearly");
        subscriptions.update(id, patch);
        assertThat(subscriptions.renew(id).getNextBillingAt()).isEqualTo(due.plusMonths(3).plusYears(1));
    }

    @Test
    void invalidStoredCycleCannotEnterDueListOrAdvanceAsMonthly() {
        var start = LocalDateTime.of(2032, 2, 29, 9, 0);
        var valid = createPlan("yearly", start);
        var invalid = createPlan("yearly", start);
        var due = LocalDateTime.of(2033, 2, 28, 9, 0);
        assertThat(valid.getNextBillingAt()).isEqualTo(due);
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        jdbc.update("UPDATE subscriptions SET billing_cycle='unknown' WHERE id=?", invalid.getId());
        assertThat(assertThrows(DcException.class, () -> subscriptions.renew(invalid.getId())).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        assertThat(subscriptions.findById(invalid.getId()).getNextBillingAt()).isEqualTo(due);
        assertThat(subscriptions.findDueForBilling(due)).extracting(Subscription::getId)
                .contains(valid.getId()).doesNotContain(invalid.getId());
    }

    private Subscription createPlan(String cycle, LocalDateTime start) {
        var plan = new Subscription();
        plan.setCustomerId("TEST-CYCLE");
        plan.setPlanCode("TEST");
        plan.setPlanName("Test");
        plan.setBillingCycle(cycle);
        plan.setStartedAt(start);
        return subscriptions.create(plan);
    }
}
