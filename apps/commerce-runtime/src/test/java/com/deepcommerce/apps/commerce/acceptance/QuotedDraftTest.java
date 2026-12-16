package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.idempotency.CommandReceipts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes = {CommerceRuntimeApplication.class, QuoteFixture.Trust.class, QuotedDraftTest.TestOrigin.class},
        properties = {"spring.config.name=commerce-runtime", "spring.main.web-application-type=servlet",
                "ce.order-search.capture-enabled=true"})
@ActiveProfiles("commerce-api")
class QuotedDraftTest extends QuoteFixture {
    @TestConfiguration
    static class TestOrigin {
        @Bean AtomicInteger pins() { return new AtomicInteger(); }

        @Bean QuotedOrderWrites.OriginSource testOnly(AtomicInteger pins) {
            return (access, cart, quote) -> new QuotedOrderWrites.Origin(access.scope(),
                    "test-release-" + pins.incrementAndGet(), "test-draft-trace");
        }
    }

    @Autowired QuotedOrderWrites drafts;
    @Autowired AtomicInteger pins;
    @Autowired PlatformTransactionManager manager;

    @Test void failedProjectionRollsBackThenOneHundredConcurrentRetriesCommitOnce() throws Exception {
        var tx = new TransactionTemplate(manager);
        var quote = tx.execute(status -> {
            try {
                split();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            jdbc.update("UPDATE carts SET channel='WEB' WHERE id=12");
            return capture();
        });
        String key = "01940838-e40a-7111-8222-89abcdef0123";
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_draft CHECK (trace_id <> 'test-draft-trace')");
        try {
            assertThatThrownBy(() -> drafts.accept(order, 12, quote, key))
                    .hasStackTraceContaining("reject_draft");
            for (var table : java.util.List.of("orders", "order_items", "order_ownership", "order_checkout_quote",
                    "scoped_command_receipt", "outbox_events")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table).isZero();
            }
            assertThat(jdbc.queryForObject("SELECT cart_status FROM carts WHERE id=12", String.class))
                    .isEqualTo("InPreparation");
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CHECK reject_draft");
        }

        var pool = Executors.newFixedThreadPool(100);
        var ready = new CountDownLatch(100);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<CommandReceipts.Result>>();
        var numbers = new HashSet<String>();
        int original = 0;
        try {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return drafts.accept(order, 12, quote, key);
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (var future : results) {
                var result = future.get(60, TimeUnit.SECONDS);
                numbers.add(result.reference());
                if (!result.replayed()) original++;
            }
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
        assertThat(original).isOne();
        assertThat(pins.get()).isEqualTo(2);
        assertThat(numbers).containsExactly(jdbc.queryForObject("SELECT order_no FROM orders", String.class));
        assertThat(jdbc.queryForObject("SELECT price_snapshot FROM order_items", BigDecimal.class))
                .isEqualByComparingTo("4000000000000000.03");
        assertThat(jdbc.queryForObject("SELECT line_total FROM order_items", BigDecimal.class))
                .isEqualByComparingTo("8000000000000000.06");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM orders o JOIN order_ownership a ON a.order_id=o.id
                JOIN order_checkout_quote l ON l.order_id=o.id
                JOIN checkout_quote_snapshot q ON q.quote_id=l.quote_id
                JOIN outbox_events e ON e.aggregate_id=CAST(o.id AS CHAR)
                WHERE o.total_amount=q.total_amount AND o.currency=q.currency AND o.customer_id=91 AND o.status='DRAFT'
                  AND a.principal_key=q.principal_key AND e.aggregate_version=o.version AND e.event_id IS NOT NULL
                  AND e.release_id=l.release_id AND l.release_id='test-release-2'
                  AND e.trace_id=l.trace_id AND l.trace_id='test-draft-trace'
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT cart_status FROM carts WHERE id=12", String.class)).isEqualTo("CheckedOut");
        jdbc.update("UPDATE checkout_quote_snapshot SET created_at='2020-01-01',expires_at='2020-01-02' WHERE cart_id=12");
        assertThat(drafts.accept(order, 12, quote, key).reference()).isIn(numbers);
        assertThatThrownBy(() -> drafts.accept(order, 12, UUID.randomUUID(), key))
                .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
        assertThat(pins.get()).isEqualTo(2);
    }
}
