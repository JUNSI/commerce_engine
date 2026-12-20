package com.deepcommerce.payment;

import com.deepcommerce.payment.application.service.PaymentOrderAccess;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.*;
import com.deepcommerce.payment.application.service.PaymentOrderCommands;
import com.deepcommerce.payment.application.service.PaymentOrderCommands.*;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PaymentOrderCommands.class, OutboxWriter.class, ObjectMapper.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PaymentEvidenceBindingTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired PaymentOrderCommands commands;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    @MockBean PaymentOrderAccess authority;
    @MockBean ChannelEvidence evidence;

    private final Caller caller = new Caller("test", "Tenant-A", "WEB");
    private final Intent intent = new Intent("ORD002", "CREDIT_CARD", new BigDecimal("200.00"), "CNY");
    private final Instant expiry = Instant.now().plusSeconds(3600);
    private final Order original = order("");
    private final AtomicReference<Confirmation> retained = new AtomicReference<>();

    private Order order(String changed) {
        return new Order("issuer", "subject", "Tenant-A", changed.equals("maison") ? "Maison-B" : "Maison-A",
                "CN", "Seller-A", "WEB", changed.equals("orderId") ? 83 : 82, intent.orderNo(),
                changed.equals("quoteId") ? "q2" : "q1", changed.equals("releaseId") ? "r2" : "r1",
                "merchant", intent.method(), intent.amount(), intent.currency(), expiry);
    }

    @BeforeEach
    void setup() {
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM payment_order_commands");
        jdbc.update("DELETE FROM payments");
        when(authority.authorize(anyString(), anyString(), anyString(), any(), anyString())).thenReturn(original);
        when(evidence.confirmed(eq(Action.PREAUTHORIZE), any(), anyString(), isNull())).thenAnswer(call -> {
            String key = call.getArgument(2);
            retained.compareAndSet(null, proof(Action.PREAUTHORIZE, key, "auth-1", null));
            assertThat(retained.get().commandKey()).isEqualTo(key);
            return retained.get();
        });
    }

    private Confirmation proof(Action action, String key, String reference, String authorization) {
        return new Confirmation(action, key, original.merchantId(), original.orderNo(), original.currency(),
                original.amount(), reference, authorization, PaymentOrderCommands.confirmationSnapshotId(original));
    }

    private Receipt preauthorize() {
        return commands.create(caller, "stable", Action.PREAUTHORIZE, intent, "trace");
    }

    private void counts(int payments, int operations) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class)).isEqualTo(payments);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_order_commands", Integer.class)).isEqualTo(operations);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isEqualTo(operations);
    }

    private void rollBackFirstAttempt() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertThat(preauthorize().status()).isEqualTo("PREAUTHORIZED");
            tx.setRollbackOnly();
        });
        assertThat(retained.get()).isNotNull();
        counts(0, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"orderId", "maison", "quoteId", "releaseId"})
    void retainedEvidenceCannotAuthorizeChangedFactsAfterRollback(String field) {
        rollBackFirstAttempt();
        when(authority.authorize(anyString(), anyString(), anyString(), any(), anyString())).thenReturn(order(field));
        assertThatThrownBy(this::preauthorize).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.CONFLICT));
        counts(0, 0);
    }

    @Test
    void missingSnapshotCannotAuthorizeEvenWithCorrectReference() {
        doAnswer(call -> new Confirmation(Action.PREAUTHORIZE, call.getArgument(2), original.merchantId(),
                original.orderNo(), original.currency(), original.amount(), "auth-1", null, null))
                .when(evidence).confirmed(eq(Action.PREAUTHORIZE), anyString(), anyString(), isNull());
        assertThatThrownBy(this::preauthorize).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.UNAVAILABLE));
        counts(0, 0);
    }

    @Test
    void committedCommandStillRejectsChangedFactsWithoutAnotherConfirmation() {
        preauthorize();
        when(authority.authorize(anyString(), anyString(), anyString(), any(), anyString())).thenReturn(order("quoteId"));
        assertThatThrownBy(this::preauthorize).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.CONFLICT));
        verify(evidence, times(1)).confirmed(eq(Action.PREAUTHORIZE), anyString(), anyString(), isNull());
        counts(1, 1);
    }

    @Test
    void concurrentUnchangedRetriesCommitOneReceiptAndEvent() throws Exception {
        rollBackFirstAttempt();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var a = pool.submit(() -> { start.await(); return preauthorize(); });
            var b = pool.submit(() -> { start.await(); return preauthorize(); });
            start.countDown();
            Receipt result = a.get(15, TimeUnit.SECONDS);
            assertThat(b.get(15, TimeUnit.SECONDS)).isEqualTo(result);
            assertThat(preauthorize()).isEqualTo(result);
            assertThat(jdbc.queryForObject("SELECT channel_reference FROM payment_order_commands", String.class))
                    .isEqualTo("auth-1");
            counts(1, 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cancellationRejectsAnotherSnapshotEvenWithTheCorrectAuthorization() {
        Receipt payment = preauthorize();
        when(evidence.confirmed(eq(Action.CANCEL), eq(original.orderNo()), anyString(), eq("auth-1")))
                .thenAnswer(call -> new Confirmation(Action.CANCEL, call.getArgument(2), original.merchantId(),
                        original.orderNo(), original.currency(), original.amount(), "void-1", "auth-1",
                        PaymentOrderCommands.confirmationSnapshotId(order("releaseId"))));
        assertThatThrownBy(() -> cancel(payment)).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.CONFLICT));
        counts(1, 1);
        assertThat(jdbc.queryForObject("SELECT status FROM payments", String.class)).isEqualTo("PREAUTHORIZED");
    }

    @Test
    void cancellationRequiresOriginalAuthorizationAndUnknownEvidenceNeverCommits() {
        Receipt payment = preauthorize();
        assertThatThrownBy(() -> cancel(payment)).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.UNAVAILABLE));
        when(evidence.confirmed(eq(Action.CANCEL), any(), anyString(), eq("auth-1")))
                .thenAnswer(call -> proof(Action.CANCEL, call.getArgument(2), "void-1", "other"))
                .thenAnswer(call -> proof(Action.CANCEL, call.getArgument(2), "void-1", "auth-1"));
        assertThatThrownBy(() -> cancel(payment)).isInstanceOfSatisfying(Rejection.class,
                ex -> assertThat(ex.failure()).isEqualTo(Failure.CONFLICT));
        counts(1, 1);
        assertThat(jdbc.queryForObject("SELECT status FROM payments", String.class)).isEqualTo("PREAUTHORIZED");
        assertThat(cancel(payment).status()).isEqualTo("CLOSED");
        assertThat(cancel(payment).status()).isEqualTo("CLOSED");
        counts(1, 2);
    }

    private Receipt cancel(Receipt payment) {
        return commands.cancel(caller, payment.paymentNo(), "cancel", "trace");
    }
}
