package com.deepcommerce.apps.commerce;

import com.deepcommerce.apps.commerce.acceptance.OrderAcceptanceCommand;
import com.deepcommerce.apps.commerce.acceptance.CheckoutAdmissionAuthority;
import com.deepcommerce.apps.commerce.acceptance.QuotedCheckoutFixture;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;
import com.deepcommerce.apps.commerce.acceptance.CheckoutOrderInput;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource.TokenStatus;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.apps.commerce.projection.OrderSearchProjection;
import com.deepcommerce.apps.commerce.projection.OrderSearchProjectionReader;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.search.OrderSearchRepository;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.InvalidInboxEventException;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.*;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.*;
import com.deepcommerce.platform.trace.TraceContext;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;

/** Normal CE application command/roles with real MySQL + Rabbit. No search service or production facts are fabricated. */
@Testcontainers
class OrderProjectionSourceTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("order_projection_source");
    @Container static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");
    private static final TransactionScope SCOPE = new TransactionScope(new TenantId("projection-tenant"),
            new MaisonId("projection-maison"), new MarketId("CN"), new SellingLegalEntityId("projection-seller"));
    private static final TenantId OTHER_TENANT = new TenantId("other-tenant");
    private static final String ISSUER = "https://projection-identity.example.invalid";
    private static final String RELEASE = "explicit-authorized-fixture-release";
    private static final String RECEIPT_KEY = "01890abc-1234-7000-8000-000000000017";
    private static final int POST_COMMIT_EXIT = 73;
    private static RSAKey signingKey;
    final AtomicReference<String> factMode = new AtomicReference<>("valid");
    final AtomicInteger factCalls = new AtomicInteger();
    final AtomicReference<Set<TransactionScope>> assignments = new AtomicReference<>(Set.of(SCOPE));
    JdbcTemplate jdbc;

    @BeforeAll
    static void generateFixtureKey() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("order-projection-fixture").generate();
    }

    @BeforeEach void reset() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
        var tables = jdbc.queryForList("SHOW TABLES", String.class);
        if (tables.contains("orders")) {
            jdbc.update("DELETE FROM scoped_command_receipt");
            jdbc.update("DELETE FROM outbox_events");
            QuotedCheckoutFixture.clear(jdbc);
            jdbc.update("DELETE FROM order_items");
            jdbc.update("DELETE FROM order_ownership");
            jdbc.update("DELETE FROM orders");
        }
        TraceContext.clear();
    }
    @AfterEach void clearTrace() { TraceContext.clear(); }

    @Test void acceptanceNeedsNoSearchAndDurableSourceSurvivesBrokerReturnAndWorkerRestart() {
        try (var api = start("commerce-api", 1)) {
            assertThat(api.getBeansOfType(OrderAcceptanceCommand.class)).hasSize(1);
            assertThat(api.getBeansOfType(OrderSearchRepository.class)).isEmpty();
            assertThat(api.containsBean("orderSearchEventListener")).isFalse();
            assertThat(api.getBeansOfType(OrderSearchProjectionReader.class)).isEmpty();
            var accepted = api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft());
            assertThat(accepted.orderId()).isPositive();
            assertThat(accepted.version()).isEqualTo(jdbc.queryForObject("SELECT version FROM orders WHERE id=?", Long.class, accepted.orderId()));
            var rows = api.getBean(OutboxEventRepository.class);
            var original = rows.findByEventId(accepted.projectionEventId()).orElseThrow();
            assertThat(original.getAggregateId()).isEqualTo(Long.toString(accepted.orderId()));
            assertThat(original.getAggregateVersion()).isEqualTo(accepted.version());
            assertThat(original.getTenantId()).isEqualTo(SCOPE.tenantId().value());
            assertThat(original.getReleaseId()).isEqualTo(RELEASE);
            assertThat(original.getProcessedAt()).isNull();
            assertThat(factCalls.get()).isEqualTo(1);
            factMode.set("do-not-requery");
            TraceContext.setTenantId("forged-polling-tenant");
            TraceContext.setTraceId("forged-polling-trace");
            try (var worker = start("commerce-worker", 0)) {
                assertThat(worker.getBeansOfType(OrderAcceptanceCommand.class)).isEmpty();
                assertThat(worker.getBeansOfType(OrderSearchRepository.class)).isEmpty();
                await(() -> rows.findByEventId(accepted.projectionEventId()).orElseThrow().getLeaseToken() != null);
                var retained = rows.findByEventId(accepted.projectionEventId()).orElseThrow();
                assertThat(retained.getProcessedAt()).isNull();
                assertThat(retained.getEventId()).isEqualTo(original.getEventId());
                assertThat(retained.getPayload()).isEqualTo(original.getPayload());
            }
            String queue = "projection-source-" + UUID.randomUUID();
            var admin = api.getBean(RabbitAdmin.class);
            admin.declareQueue(QueueBuilder.durable(queue).build());
            admin.declareBinding(new Binding(queue, Binding.DestinationType.QUEUE, "domain.events", OrderSearchProjection.ROUTING_KEY, null));
            try (var restarted = start("commerce-worker", 0)) {
                jdbc.update("UPDATE outbox_events SET lease_until=TIMESTAMPADD(SECOND,-1,UTC_TIMESTAMP(3)) WHERE event_id=?", accepted.projectionEventId());
                restarted.getBean(OutboxRelayPoller.class).pollAndRelay();
                var message = restarted.getBean(RabbitTemplate.class).receive(queue, 10000);
                assertThat(message).isNotNull();
                var event = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).deserialize(message.getBody());
                assertThat(event.getId()).isEqualTo(original.getEventId());
                assertThat(event.getTime().toInstant()).isEqualTo(original.getCreatedAt());
                assertThat(event.getExtension("tenantid")).isEqualTo(SCOPE.tenantId().value());
                assertThat(event.getExtension("traceid")).isEqualTo("explicit-fixture-origin-trace");
                assertThat(event.getExtension("releaseid")).isEqualTo(RELEASE);
                var snapshot = restarted.getBean(OrderSearchProjectionReader.class).read(event);
                assertThat(snapshot.orderId()).isEqualTo(accepted.orderId());
                assertThat(snapshot.version()).isEqualTo(accepted.version());
                assertThat(snapshot.scope()).isEqualTo(SCOPE);
                assertThat(snapshot.totalAmount()).isEqualByComparingTo("12.34");
                assertThat(snapshot.status()).isEqualTo("DRAFT");
                assertThat(factCalls.get()).isEqualTo(1);
                await(() -> rows.findByEventId(accepted.projectionEventId()).orElseThrow().getProcessedAt() != null);
            } finally { admin.deleteQueue(queue); }
        }
    }

    @ParameterizedTest @ValueSource(ints={0,2})
    void absentOrAmbiguousTrustedFactPortDoesNotAcceptOrPersistOrder(int providers) {
        try (var api = start("commerce-api", providers)) {
            assertThatThrownBy(() -> api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft()))
                    .isInstanceOfSatisfying(DcException.class, error -> {
                        assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                        assertThat(error.isRetryable()).isTrue();
                    });
            assertEmpty();
            assertThat(factCalls.get()).isZero();
        }
    }

    @ParameterizedTest @ValueSource(strings={"tenant","version","channel","missing-channel","null"})
    void inconsistentFactsRollbackOrderScopeAndProjectionTogether(String mode) {
        factMode.set(mode);
        try (var api = start("commerce-api", 1)) {
            assertThatThrownBy(() -> api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft()))
                    .isInstanceOf(DcException.class);
            assertEmpty();
            assertThat(factCalls.get()).isEqualTo(1);
        }
    }

    @Test void failedDurableSourceInsertRollsBackFlushedAcceptedOrderAndOwnership() {
        try (var api = start("commerce-api", 1)) {
            jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_projection_fixture CHECK(event_type <> '" + OrderSearchProjection.EVENT_TYPE + "')");
            try {
                assertThatThrownBy(() -> api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft()))
                        .isInstanceOf(DataAccessException.class)
                        .hasRootCauseInstanceOf(SQLException.class)
                        .hasStackTraceContaining("Check constraint 'reject_projection_fixture' is violated");
            } finally { jdbc.execute("ALTER TABLE outbox_events DROP CHECK reject_projection_fixture"); }
            assertEmpty();
        }
    }

    @Test void outerBusinessRollbackAlsoRemovesProjectionSource() {
        try (var api = start("commerce-api", 1)) {
            new TransactionTemplate(api.getBean(PlatformTransactionManager.class)).executeWithoutResult(status -> {
                api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft());
                status.setRollbackOnly();
            });
            assertEmpty();
        }
    }

    @Test void concurrentOrderCommandsReplayTheOriginalCompleteReceipt() throws Exception {
        try (var api = start("commerce-api", 1)) {
            var caller = serviceCaller(api);
            var command = api.getBean(OrderAcceptanceCommand.class);
            var ready = new CountDownLatch(100);
            var release = new CountDownLatch(1);
            var workers = Executors.newFixedThreadPool(100);
            var requests = new ArrayList<Future<OrderAcceptanceCommand.AcceptedOrder>>();
            OrderAcceptanceCommand.AcceptedOrder original;
            try {
                for (int i = 0; i < 100; i++) {
                    requests.add(workers.submit(() -> {
                        ready.countDown();
                        if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Requests not released");
                        return command.acceptOrderIdempotently(caller, SCOPE, RECEIPT_KEY, fixtureDigest(), OrderProjectionSourceTest::draft);
                    }));
                }
                assertThat(ready.await(15, TimeUnit.SECONDS)).isTrue();
                release.countDown();
                original = requests.get(0).get(25, TimeUnit.SECONDS);
                for (var request : requests) assertThat(request.get(25, TimeUnit.SECONDS)).isEqualTo(original);
            } finally {
                release.countDown();
                workers.shutdownNow();
                assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            }
            assertOnlyOneAcceptedOrder(original);
            assertThat(factCalls.get()).isEqualTo(1);
            byte[] changed = fixtureDigest();
            changed[0]++;
            assertThatThrownBy(() -> command.acceptOrderIdempotently(caller, SCOPE, RECEIPT_KEY, changed,
                    () -> { throw new AssertionError("A conflict cannot obtain a draft"); }))
                    .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
            var otherMaison = new TransactionScope(SCOPE.tenantId(), new MaisonId("other-maison"), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
            assignments.set(Set.of(SCOPE, otherMaison));
            assertThatThrownBy(() -> command.acceptOrderIdempotently(caller, otherMaison, RECEIPT_KEY, fixtureDigest(),
                    () -> { throw new AssertionError("Another scope cannot obtain a draft or replay this receipt"); }))
                    .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));
            assignments.set(Set.of());
            assertThatThrownBy(() -> command.acceptOrderIdempotently(caller, SCOPE, RECEIPT_KEY, fixtureDigest(),
                    () -> { throw new AssertionError("Revoked access cannot replay the receipt"); }))
                    .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertOnlyOneAcceptedOrder(original);
            var otherTenantScope = new TransactionScope(OTHER_TENANT, SCOPE.maisonId(), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
            assignments.set(Set.of(SCOPE, otherTenantScope));
            var otherCaller = authenticate(api, OTHER_TENANT, Kind.SERVICE);
            var otherOrder = command.acceptOrderIdempotently(otherCaller, otherTenantScope, RECEIPT_KEY, fixtureDigest(),
                    OrderProjectionSourceTest::draft);
            assertThat(otherOrder.orderId()).isNotEqualTo(original.orderId());
            assertThat(otherOrder.projectionEventId()).isNotEqualTo(original.projectionEventId());
            assertThat(tableCount("orders")).isEqualTo(2);
            assertThat(tableCount("scoped_command_receipt")).isEqualTo(2);
            assertThat(tableCount("outbox_events")).isEqualTo(2);
        }
    }

    @Test void receiptWriteFailureRollsBackOrderOwnershipAndOutbox() {
        try (var api = start("commerce-api", 1)) {
            var caller = serviceCaller(api);
            var command = api.getBean(OrderAcceptanceCommand.class);
            jdbc.execute("ALTER TABLE scoped_command_receipt ADD CONSTRAINT reject_receipt_fixture CHECK(result_id IS NULL)");
            try {
                assertThatThrownBy(() -> command.acceptOrderIdempotently(caller, SCOPE, RECEIPT_KEY, fixtureDigest(),
                        OrderProjectionSourceTest::draft))
                        .isInstanceOf(DataAccessException.class).hasStackTraceContaining("reject_receipt_fixture");
                assertThat(factCalls.get()).isEqualTo(1);
                assertEmpty();
                assertThat(tableCount("scoped_command_receipt")).isZero();
            } finally {
                jdbc.execute("ALTER TABLE scoped_command_receipt DROP CHECK reject_receipt_fixture");
            }
            var original = command.acceptOrderIdempotently(caller, SCOPE, RECEIPT_KEY, fixtureDigest(), OrderProjectionSourceTest::draft);
            assertOnlyOneAcceptedOrder(original);
        }
    }

    @Test void orderReceiptSurvivesProcessExitAfterCommitBeforeReturn(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        var capture = tmp.resolve("crash-fixture.log");
        var commandLine = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                CrashAfterCommitFixture.class.getName()));
        commandLine.addAll(List.of(runtimeArguments("commerce-api")));
        var process = new ProcessBuilder(commandLine).redirectErrorStream(true).redirectOutput(capture.toFile()).start();
        try {
            assertThat(process.waitFor(55, TimeUnit.SECONDS)).as("test Commerce process exited").isTrue();
            assertThat(process.exitValue()).as("last fixture lines: %s", lastFixtureLines(capture)).isEqualTo(POST_COMMIT_EXIT);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
        var original = jdbc.queryForObject("SELECT result_id, order_version, projection_event_id FROM scoped_command_receipt",
                (row, n) -> new OrderAcceptanceCommand.AcceptedOrder(row.getLong(1), row.getLong(2), row.getString(3)));
        assertThat(original).isNotNull();
        assertOnlyOneAcceptedOrder(original);
        jdbc.update("UPDATE orders SET version=version+1 WHERE id=?", original.orderId());
        try (var api = start("commerce-api", 0)) {
            var replay = api.getBean(OrderAcceptanceCommand.class).acceptOrderIdempotently(serviceCaller(api), SCOPE, RECEIPT_KEY,
                    fixtureDigest(), () -> { throw new AssertionError("Replay must not obtain a draft"); });
            assertThat(replay).isEqualTo(original);
            assertOnlyOneAcceptedOrder(original);
            assertThat(factCalls.get()).isZero();
        }
    }

    @Test void checkoutHttpAuthenticatesAndReplaysTheSameTrustedOrder() throws Exception {
        var delegated = new AtomicBoolean(true);
        var quoted = new AtomicInteger();
        var selected = new AtomicReference<UUID>();
        var foreignScope = new TransactionScope(OTHER_TENANT, SCOPE.maisonId(), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
        assignments.set(Set.of(SCOPE, foreignScope));
        var source = new CheckoutAdmissionAuthority() {
            @Override public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
                if (!delegated.get() || !SCOPE.tenantId().equals(caller.tenant())) {
                    throw new DcException(DcErrorCode.FORBIDDEN);
                }
                return SCOPE;
            }

            @Override public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
                quoted.incrementAndGet();
                assertThat(cart.getCustomerId()).isEqualTo("71");
                assertThat(input.shippingAddress().city()).isEqualTo("Fixture City");
                assertThat(input.draft()).isTrue();
                var order = draft();
                order.setCustomerId(Long.valueOf(cart.getCustomerId()));
                order.setTotalAmount(new BigDecimal("999.99"));
                order.setCurrency("USD");
                return new PreparedCheckout(selected.get(), order);
            }
        };
        try (var api = startCheckout(source)) {
            selected.set(QuotedCheckoutFixture.seed(api, SCOPE, "checkout-owned", 71));
            QuotedCheckoutFixture.seed(api, foreignScope, "checkout-owned", 72);
            QuotedCheckoutFixture.seed(api, foreignScope, "checkout-foreign", 73);
            try {
                String body = """
                        {"cartId":"checkout-owned","shippingAddress":{"city":"Fixture City","latitude":12.30},
                         "draft":true,"corporateFields":{"b":2.0,"a":{"flag":true}},"amount":0.01}
                        """;
                var client = HttpClient.newHttpClient();
                String authorization = bearer(SCOPE.tenantId(), Kind.SERVICE);
                assertThat(postCheckout(client, api, null, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(401);
                assertThat(postCheckout(client, api, bearer(SCOPE.tenantId(), Kind.CUSTOMER), RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(401);
                assertThat(postCheckout(client, api, bearer(OTHER_TENANT, Kind.SERVICE), RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(403);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "MOBILE", body).statusCode()).isEqualTo(400);
                assertThat(postCheckout(client, api, authorization, null, "WEB", body).statusCode()).isEqualTo(400);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", "{\"cartId\":\"checkout-owned\"}").statusCode()).isEqualTo(400);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB",
                        body.replace("\"draft\":true", "\"draft\":true,\"draft\":false")).statusCode()).isEqualTo(400);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB",
                        body.replace("checkout-owned", "checkout-foreign")).statusCode()).isEqualTo(422);
                assertThat(quoted.get()).isZero();
                assertEmpty();
                assertThat(tableCount("scoped_command_receipt")).isZero();

                HttpResponse<String> first;
                int concurrentRequests = 100;
                var workers = Executors.newFixedThreadPool(concurrentRequests);
                try {
                    var ready = new CountDownLatch(concurrentRequests);
                    var go = new CountDownLatch(1);
                    var attempts = new ArrayList<Future<HttpResponse<String>>>();
                    for (int attempt = 0; attempt < concurrentRequests; attempt++) {
                        attempts.add(workers.submit(() -> {
                            ready.countDown();
                            if (!go.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture start timeout");
                            return postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body);
                        }));
                    }
                    assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                    go.countDown();
                    first = attempts.get(0).get(15, TimeUnit.SECONDS);
                    for (var attempt : attempts) {
                        var response = attempt.get(15, TimeUnit.SECONDS);
                        assertThat(response.statusCode()).isEqualTo(201);
                        assertThat(response.body()).isEqualTo(first.body());
                    }
                } finally {
                    workers.shutdownNow();
                    assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
                }
                assertThat(first.headers().firstValue("Cache-Control")).contains("no-store");
                var payload = api.getBean(com.fasterxml.jackson.databind.ObjectMapper.class).readTree(first.body()).path("data");
                assertThat(payload.path("orderId").asLong()).isPositive();
                assertThat(payload.path("version").asLong()).isZero();
                assertThat(payload.has("projectionEventId")).isFalse();
                assertThat(jdbc.queryForObject("SELECT total_amount FROM orders", BigDecimal.class)).isEqualByComparingTo("41.50");
                assertThat(jdbc.queryForObject("SELECT currency FROM orders", String.class)).isEqualTo("CNY");
                assertThat(jdbc.queryForObject("SELECT customer_id FROM orders", Long.class)).isEqualTo(71L);
                assertQuotedOrder(selected.get());
                factMode.set("do-not-requery");
                jdbc.update("UPDATE orders SET version=version+1");
                var replay = postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", """
                        {"corporateFields":{"a":{"flag":true},"b":2},"draft":true,"shippingAddress":{"latitude":12.3,
                         "city":"Fixture City"},"cartId":"checkout-owned","amount":700.00}
                        """);
                assertThat(replay.statusCode()).isEqualTo(201);
                assertThat(replay.body()).isEqualTo(first.body());
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body.replace("Fixture City", "Changed"))
                        .statusCode()).isEqualTo(409);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "CRC", body).statusCode()).isEqualTo(409);
                assertThat(postCheckout(client, api, authorization, "01890abc-1234-7000-8000-000000000030", "WEB", body)
                        .statusCode()).isEqualTo(409);
                delegated.set(false);
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(403);
                assertThat(quoted.get()).isEqualTo(2);
                assertThat(factCalls.get()).isEqualTo(1);
                assertThat(tableCount("orders")).isEqualTo(1);
                assertThat(tableCount("outbox_events")).isEqualTo(1);
                assertThat(tableCount("scoped_command_receipt")).isEqualTo(1);
            } finally {
                QuotedCheckoutFixture.clear(jdbc);
            }
        }
    }

    @Test void checkoutHttpRetainsCartOnRequoteAndRollsBackAllWritesWhenPublicationFails() throws Exception {
        var selected = new AtomicReference<UUID>();
        var source = new CheckoutAdmissionAuthority() {
            @Override public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
                return SCOPE;
            }

            @Override public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
                return new PreparedCheckout(selected.get(), draft());
            }
        };
        try (var api = startCheckout(source)) {
            UUID active = QuotedCheckoutFixture.seed(api, SCOPE, "checkout-rollback", 71);
            try {
                selected.set(QuotedCheckoutFixture.expiredCopy(jdbc, active));
                String body = "{\"cartId\":\"checkout-rollback\",\"shippingAddress\":{\"city\":\"Fixture\"},\"draft\":true}";
                var client = HttpClient.newHttpClient();
                String authorization = bearer(SCOPE.tenantId(), Kind.SERVICE);
                var expired = postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body);
                assertThat(expired.statusCode()).isEqualTo(409);
                assertThat(expired.body()).contains("DC-ORD-006");
                assertNoCheckoutWrites("checkout-rollback");

                selected.set(active);
                factMode.set("null");
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(503);
                assertNoCheckoutWrites("checkout-rollback");
                factMode.set("valid");
                assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(201);
                assertQuotedOrder(active);
                assertThat(tableCount("scoped_command_receipt")).isEqualTo(1);
                assertThat(tableCount("outbox_events")).isEqualTo(1);
            } finally {
                QuotedCheckoutFixture.clear(jdbc);
            }
        }
    }

    private void assertNoCheckoutWrites(String checkout) {
        assertEmpty();
        assertThat(tableCount("order_items")).isZero();
        assertThat(tableCount("order_checkout_quote")).isZero();
        assertThat(tableCount("scoped_command_receipt")).isZero();
        assertThat(jdbc.queryForMap("SELECT cart_status, version, total_amount FROM carts WHERE cart_no=?", checkout))
                .containsEntry("cart_status", "InPreparation").containsEntry("version", 0L)
                .containsEntry("total_amount", "0.01");
    }

    private void assertQuotedOrder(UUID quoteId) {
        assertThat(jdbc.queryForObject("SELECT quote_id FROM order_checkout_quote", String.class)).isEqualTo(quoteId.toString());
        assertThat(jdbc.queryForObject("""
                SELECT quote.total_amount FROM order_checkout_quote accepted
                JOIN checkout_quote_snapshot quote ON quote.quote_id=accepted.quote_id
                """, BigDecimal.class)).isEqualByComparingTo("41.50");
        assertThat(jdbc.queryForObject("""
                SELECT cart.cart_status FROM order_checkout_quote accepted JOIN carts cart ON cart.id=accepted.cart_id
                """, String.class)).isEqualTo("CheckedOut");
        var lines = jdbc.queryForList("""
                SELECT line_id, sku_id, qty, currency, price_snapshot, line_total FROM order_items ORDER BY line_id
                """);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("line_id", 1).containsEntry("sku_id", "fixture-product")
                .containsEntry("qty", 2).containsEntry("currency", "CNY")
                .containsEntry("price_snapshot", new BigDecimal("20.00")).containsEntry("line_total", new BigDecimal("38.00"));
        assertThat(lines.get(1)).containsEntry("line_id", 2).containsEntry("sku_id", "fixture-service")
                .containsEntry("qty", 1).containsEntry("currency", "CNY")
                .containsEntry("price_snapshot", new BigDecimal("1.00")).containsEntry("line_total", new BigDecimal("1.00"));
    }

    @Test void checkoutHttpReplaysPreviouslyCommittedReceiptAcrossTheQuoteUpgrade() throws Exception {
        var delegated = new AtomicBoolean(true);
        var source = new CheckoutAdmissionAuthority() {
            @Override public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
                if (!delegated.get() || !"pilot-checkout".equals(input.cartId())) {
                    throw new DcException(DcErrorCode.FORBIDDEN);
                }
                return SCOPE;
            }

            @Override public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
                throw new AssertionError("A committed receipt must replay without reading the cart or selecting a quote");
            }
        };
        try (var api = startCheckout(source)) {
            // Build the previous HTTP digest independently of the current binder.
            byte[] previousDigest = checkoutFixtureDigest("pilot-checkout");
            var accepted = api.getBean(OrderAcceptanceCommand.class).acceptOrderIdempotently(serviceCaller(api), SCOPE,
                    RECEIPT_KEY, previousDigest, OrderProjectionSourceTest::draft);
            String body = "{\"cartId\":\"pilot-checkout\",\"shippingAddress\":{\"city\":\"Fixture\"},\"draft\":true}";
            var client = HttpClient.newHttpClient();
            String authorization = bearer(SCOPE.tenantId(), Kind.SERVICE);
            var replay = postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body);
            assertThat(replay.statusCode()).isEqualTo(201);
            assertThat(api.getBean(com.fasterxml.jackson.databind.ObjectMapper.class).readTree(replay.body()).path("data")
                    .path("orderId").asLong()).isEqualTo(accepted.orderId());
            assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body.replace("Fixture", "Changed"))
                    .statusCode()).isEqualTo(409);
            assertThat(postCheckout(client, api, authorization, "01890abc-1234-7000-8000-000000000031", "WEB", body)
                    .statusCode()).isEqualTo(422);
            delegated.set(false);
            assertThat(postCheckout(client, api, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(403);
            assertOnlyOneAcceptedOrder(accepted);
            assertThat(tableCount("order_checkout_quote")).isZero();
            assertThat(tableCount("order_items")).isZero();
        }
    }

    @Test void checkoutHttpIsolatesSameKeyAndPreservesAnUnresolvedReceipt() throws Exception {
        var otherScope = new TransactionScope(OTHER_TENANT, SCOPE.maisonId(), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
        assignments.set(Set.of(SCOPE, otherScope));
        var selected = new java.util.concurrent.ConcurrentHashMap<TransactionScope, UUID>();
        var quoteReads = new AtomicInteger();
        var source = new CheckoutAdmissionAuthority() {
            @Override public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
                return SCOPE.tenantId().equals(caller.tenant()) ? SCOPE : otherScope;
            }

            @Override public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
                quoteReads.incrementAndGet();
                var order = draft();
                order.setCustomerId(Long.valueOf(cart.getCustomerId()));
                return new PreparedCheckout(selected.get(scope), order);
            }
        };
        String cartNumber = "checkout-shared-number";
        try (var api = startCheckout(source)) {
            selected.put(SCOPE, QuotedCheckoutFixture.seed(api, SCOPE, cartNumber, 71));
            selected.put(otherScope, QuotedCheckoutFixture.seed(api, otherScope, cartNumber, 72));
            var caller = serviceCaller(api);
            String scopeTenant = SCOPE.tenantId().value();
            String openClaim = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
            var actorDigest = ScopedCommandReceipts.digest(caller.issuer(), caller.audience(), caller.kind().name(), caller.subject());
            var requestDigest = ScopedCommandReceipts.digest("order-accept-v1", SCOPE.maisonId().value(),
                    SCOPE.marketId().value(), SCOPE.sellingLegalEntityId().value(),
                    HexFormat.of().formatHex(checkoutFixtureDigest(cartNumber)));
            jdbc.update("""
                    INSERT INTO scoped_command_receipt
                        (tenant_id, actor_digest, command_name, request_key, request_digest, claim_id)
                    VALUES (?,?,'ORDER_ACCEPT',UNHEX(REPLACE(?, '-', '')),?,UNHEX(REPLACE(?, '-', '')))
                    """, scopeTenant, actorDigest, RECEIPT_KEY, requestDigest, openClaim);
            try {
                String request = """
                        {"cartId":"checkout-shared-number","shippingAddress":{"city":"Fixture"},"draft":true}
                        """;
                var client = HttpClient.newHttpClient();
                String a = bearer(SCOPE.tenantId(), Kind.SERVICE);
                String b = bearer(OTHER_TENANT, Kind.SERVICE);
                assertThat(postCheckout(client, api, a, RECEIPT_KEY, "WEB", request).statusCode()).isEqualTo(503);
                assertThat(quoteReads.get()).isZero();
                assertNoCheckoutWritesExceptUnresolvedReceipt(cartNumber, scopeTenant);

                var otherOrder = postCheckout(client, api, b, RECEIPT_KEY, "WEB", request);
                assertThat(otherOrder.statusCode()).isEqualTo(201);
                var replay = postCheckout(client, api, b, RECEIPT_KEY, "WEB", request);
                assertThat(replay.statusCode()).isEqualTo(201);
                assertThat(replay.body()).isEqualTo(otherOrder.body());

                assertThat(postCheckout(client, api, a, RECEIPT_KEY, "WEB", request).statusCode()).isEqualTo(503);
                assertThat(jdbc.queryForMap("""
                        SELECT HEX(claim_id) AS claim, result_id, order_version, projection_event_id
                        FROM scoped_command_receipt WHERE tenant_id=?
                        """, scopeTenant))
                        .containsEntry("claim", openClaim.replace("-", "").toUpperCase(Locale.ROOT))
                        .containsEntry("result_id", null).containsEntry("order_version", null)
                        .containsEntry("projection_event_id", null);
                assertThat(jdbc.queryForList("""
                        SELECT linked.tenant_id FROM order_checkout_quote linked JOIN orders o ON linked.order_id=o.id
                        WHERE o.customer_id=72
                        """, String.class)).containsExactly(OTHER_TENANT.value());
                assertThat(quoteReads.get()).isOne();
                assertThat(tableCount("orders")).isOne();
                assertThat(tableCount("outbox_events")).isOne();
                assertThat(tableCount("scoped_command_receipt")).isEqualTo(2);
            } finally {
                QuotedCheckoutFixture.clear(jdbc);
            }
        }
    }

    private void assertNoCheckoutWritesExceptUnresolvedReceipt(String cartNumber, String tenant) {
        assertEmpty();
        assertThat(tableCount("order_items")).isZero();
        assertThat(tableCount("order_checkout_quote")).isZero();
        assertThat(tableCount("scoped_command_receipt")).isOne();
        assertThat(jdbc.queryForMap("""
                SELECT c.cart_status, c.version, c.total_amount
                FROM carts c JOIN cart_ownership owned ON owned.cart_id=c.id
                WHERE owned.tenant_id=? AND owned.cart_no=?
                """, tenant, cartNumber))
                .containsEntry("cart_status", "InPreparation").containsEntry("version", 0L)
                .containsEntry("total_amount", "0.01");
    }

    private static byte[] checkoutFixtureDigest(String cartNumber) {
        return ScopedCommandReceipts.digest("checkout-http-v1", "WEB", cartNumber, "true", null,
                null, null, "Fixture", null, null, null, null, null, null, null,
                "false", null, null, null);
    }

    @Test void checkoutHttpRemainsClosedByDefaultAndUnavailableWithoutAnAuthority() throws Exception {
        String body = "{\"cartId\":\"fixture\",\"shippingAddress\":{}}";
        var client = HttpClient.newHttpClient();
        String authorization = bearer(SCOPE.tenantId(), Kind.SERVICE);
        try (var disabled = start("commerce-api", 1)) {
            assertThat(postCheckout(client, disabled, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(404);
        }
        try (var enabled = startCheckout(null)) {
            assertThat(postCheckout(client, enabled, authorization, RECEIPT_KEY, "WEB", body).statusCode()).isEqualTo(503);
            assertEmpty();
            assertThat(tableCount("scoped_command_receipt")).isZero();
        }
    }

    @Test void checkoutHttpRecoversWhenItsServerDiesAfterCommit(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        var ready = tmp.resolve("checkout-ready");
        var capture = tmp.resolve("checkout-server.log");
        var commandLine = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                CheckoutHttpCrashFixture.class.getName(), ready.toString()));
        commandLine.addAll(List.of(runtimeArguments("commerce-api")));
        commandLine.add("--ce.checkout.http.enabled=true");
        var process = new ProcessBuilder(commandLine).redirectErrorStream(true).redirectOutput(capture.toFile()).start();
        String body = "{\"cartId\":\"checkout-crash\",\"shippingAddress\":{\"city\":\"Fixture\"},\"draft\":true}";
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
            while (process.isAlive() && !Files.exists(ready) && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            assertThat(ready).as("last fixture lines: %s", lastFixtureLines(capture)).exists();
            var endpoint = Files.readAllLines(ready);
            assertThatThrownBy(() -> postCheckout(HttpClient.newHttpClient(), Integer.parseInt(endpoint.get(0)),
                    endpoint.get(1), RECEIPT_KEY, "WEB", body)).isInstanceOf(IOException.class);
            assertThat(process.waitFor(12, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as("last fixture lines: %s", lastFixtureLines(capture)).isEqualTo(POST_COMMIT_EXIT);
            var original = jdbc.queryForObject("SELECT result_id, order_version, projection_event_id FROM scoped_command_receipt",
                    (row, n) -> new OrderAcceptanceCommand.AcceptedOrder(row.getLong(1), row.getLong(2), row.getString(3)));
            assertThat(original).isNotNull();
            assertOnlyOneAcceptedOrder(original);
            var pinnedQuote = UUID.fromString(jdbc.queryForObject("SELECT quote_id FROM order_checkout_quote", String.class));
            assertQuotedOrder(pinnedQuote);
            jdbc.update("UPDATE orders SET version=version+1 WHERE id=?", original.orderId());
            factMode.set("do-not-requery");
            try (var api = startCheckout(crashCheckoutAuthority(false, () -> null))) {
                var replay = postCheckout(HttpClient.newHttpClient(), api, bearer(SCOPE.tenantId(), Kind.SERVICE),
                        RECEIPT_KEY, "WEB", body);
                assertThat(replay.statusCode()).isEqualTo(201);
                var output = api.getBean(com.fasterxml.jackson.databind.ObjectMapper.class).readTree(replay.body()).path("data");
                assertThat(output.path("orderId").asLong()).isEqualTo(original.orderId());
                assertThat(output.path("version").asLong()).isEqualTo(original.version());
                assertOnlyOneAcceptedOrder(original);
                assertThat(factCalls.get()).isZero();
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
            if (jdbc.queryForList("SHOW TABLES", String.class).contains("carts")) {
                QuotedCheckoutFixture.clear(jdbc);
            }
        }
    }

    public static class CheckoutHttpCrashFixture {
        public static void main(String[] args) throws Exception {
            generateFixtureKey();
            var fixture = new OrderProjectionSourceTest();
            Path ready = Path.of(args[0]);
            var quote = new AtomicReference<UUID>();
            try (var api = fixture.start("commerce-api", 1, Arrays.copyOfRange(args, 1, args.length),
                    crashCheckoutAuthority(true, quote::get))) {
                quote.set(QuotedCheckoutFixture.seed(api, SCOPE, "checkout-crash", 81L));
                int port = ((ServletWebServerApplicationContext) api).getWebServer().getPort();
                Path staged = ready.resolveSibling("checkout-ready.tmp");
                Files.writeString(staged, port + "\n" + bearer(SCOPE.tenantId(), Kind.SERVICE) + "\n");
                Files.move(staged, ready, StandardCopyOption.ATOMIC_MOVE);
                new CountDownLatch(1).await();
            }
        }
    }

    private static CheckoutAdmissionAuthority crashCheckoutAuthority(boolean exitAfterCommit, Supplier<UUID> quote) {
        return new CheckoutAdmissionAuthority() {
            @Override public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
                if (!SCOPE.tenantId().equals(caller.tenant()) || !"checkout-crash".equals(input.cartId())) {
                    throw new DcException(DcErrorCode.FORBIDDEN);
                }
                return SCOPE;
            }

            @Override public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
                if (!exitAfterCommit) throw new AssertionError("HTTP replay must not obtain a new draft");
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { Runtime.getRuntime().halt(POST_COMMIT_EXIT); }
                });
                return new PreparedCheckout(quote.get(), draft());
            }
        };
    }

    private ConfigurableApplicationContext startCheckout(CheckoutAdmissionAuthority source) {
        var args = new ArrayList<>(List.of(runtimeArguments("commerce-api")));
        args.add("--ce.checkout.http.enabled=true");
        return start("commerce-api", 1, args.toArray(String[]::new), source);
    }

    private static HttpResponse<String> postCheckout(HttpClient client, ConfigurableApplicationContext context,
            String authorization, String key, String channel, String body) throws Exception {
        int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
        return postCheckout(client, port, authorization, key, channel, body);
    }

    private static HttpResponse<String> postCheckout(HttpClient client, int port,
            String authorization, String key, String channel, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/orders"))
                .timeout(Duration.ofSeconds(8)).header("Content-Type", "application/json").header("X-Channel", channel)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (authorization != null) request.header("Authorization", authorization);
        if (key != null) request.header("Idempotency-Key", key);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    public static class CrashAfterCommitFixture {
        public static void main(String[] arguments) throws Exception {
            generateFixtureKey();
            var fixture = new OrderProjectionSourceTest();
            try (var api = fixture.start("commerce-api", 1, arguments)) {
                api.getBean(OrderAcceptanceCommand.class).acceptOrderIdempotently(serviceCaller(api), SCOPE, RECEIPT_KEY,
                        fixtureDigest(), () -> {
                            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                                @Override public void afterCommit() { Runtime.getRuntime().halt(POST_COMMIT_EXIT); }
                            });
                            return draft();
                        });
                throw new IllegalStateException("Receipt call returned before the expected process exit");
            }
        }
    }

    private static String lastFixtureLines(Path file) throws Exception {
        var lines = Files.readAllLines(file);
        return String.join("\n", lines.subList(Math.max(0, lines.size() - 18), lines.size()));
    }

    private static byte[] fixtureDigest() {
        return java.util.HexFormat.of().parseHex("a4".repeat(32));
    }

    private int tableCount(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private void assertOnlyOneAcceptedOrder(OrderAcceptanceCommand.AcceptedOrder original) {
        assertThat(tableCount("orders")).isEqualTo(1);
        assertThat(tableCount("order_ownership")).isEqualTo(1);
        assertThat(tableCount("outbox_events")).isEqualTo(1);
        assertThat(tableCount("scoped_command_receipt")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT event_id FROM outbox_events", String.class)).isEqualTo(original.projectionEventId());
        assertThat(jdbc.queryForObject("SELECT result_id FROM scoped_command_receipt", Long.class)).isEqualTo(original.orderId());
    }

    @Test void unassignedScopeAndUnverifiedGuestOrPaidInputAreRefused() {
        try (var api = start("commerce-api", 1)) {
            var command = api.getBean(OrderAcceptanceCommand.class);
            assertThatThrownBy(() -> command.acceptOrder(null, SCOPE, draft())).isInstanceOf(DcException.class);
            assertThatThrownBy(() -> command.acceptOrder(authenticate(api, SCOPE.tenantId(), Kind.CUSTOMER), SCOPE, draft()))
                    .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> command.acceptOrder(authenticate(api, OTHER_TENANT, Kind.SERVICE), SCOPE, draft())).isInstanceOf(DcException.class);
            var unassigned = new TransactionScope(SCOPE.tenantId(), new MaisonId("unassigned-maison"), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
            assertThatThrownBy(() -> command.acceptOrder(serviceCaller(api), unassigned, draft())).isInstanceOf(DcException.class);
            var guest = draft(); guest.setGuest(true);
            assertThatThrownBy(() -> command.acceptOrder(serviceCaller(api), SCOPE, guest)).isInstanceOf(DcException.class);
            var paid = draft(); paid.setStatus("PAID");
            assertThatThrownBy(() -> command.acceptOrder(serviceCaller(api), SCOPE, paid)).isInstanceOf(DcException.class);
            assertEmpty();
        }
    }

    @Test void workerReaderRefusesUnknownIdChangedTenantOrChangedSnapshot() {
        try (var api = start("commerce-api", 1)) {
            var accepted = api.getBean(OrderAcceptanceCommand.class).acceptOrder(serviceCaller(api), SCOPE, draft());
            var stored = api.getBean(OutboxEventRepository.class).findByEventId(accepted.projectionEventId()).orElseThrow();
            CloudEvent original = CloudEventUtils.fromOutbox(stored);
            try (var worker = start("commerce-worker", 0)) {
                var reader = worker.getBean(OrderSearchProjectionReader.class);
                assertThat(reader.read(original).scope()).isEqualTo(SCOPE);
                assertThatThrownBy(() -> reader.read(CloudEventBuilder.from(original).withId("unknown-origin-id").build()))
                        .isInstanceOf(InvalidInboxEventException.class);
                assertThatThrownBy(() -> reader.read(CloudEventBuilder.from(original).withId(original.getId() + " ").build()))
                        .isInstanceOf(InvalidInboxEventException.class);
                assertThatThrownBy(() -> reader.read(CloudEventBuilder.from(original).withExtension("tenantid", "forged-tenant").build()))
                        .isInstanceOf(InvalidInboxEventException.class);
                var changed = CloudEventBuilder.from(original).withData("application/json",
                        stored.getPayload().replace("12.34", "999.99").getBytes(java.nio.charset.StandardCharsets.UTF_8)).build();
                assertThatThrownBy(() -> reader.read(changed)).isInstanceOf(InvalidInboxEventException.class);
            }
        }
    }

    private ConfigurableApplicationContext start(String role, int providers) {
        return start(role, providers, runtimeArguments(role));
    }

    private ConfigurableApplicationContext start(String role, int providers, String[] arguments) {
        return start(role, providers, arguments, null);
    }

    private ConfigurableApplicationContext start(String role, int providers, String[] arguments, CheckoutAdmissionAuthority checkout) {
        var application = CommerceRuntimeApplication.application();
        if (role.equals("commerce-api")) application.addInitializers(context -> {
            var keys = new JWKSet(signingKey.toPublicJWK());
            var identities = new CommerceIdentitySource.Snapshot(List.of(
                    new CommerceIdentitySource.Binding(SCOPE.tenantId(), Kind.SERVICE, ISSUER, audience(SCOPE.tenantId(), Kind.SERVICE), keys),
                    new CommerceIdentitySource.Binding(OTHER_TENANT, Kind.SERVICE, ISSUER, audience(OTHER_TENANT, Kind.SERVICE), keys),
                    new CommerceIdentitySource.Binding(SCOPE.tenantId(), Kind.CUSTOMER, ISSUER, audience(SCOPE.tenantId(), Kind.CUSTOMER), keys)));
            context.getBeanFactory().registerSingleton("verifiedFixtureIdentities", new CommerceIdentitySource() {
                @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(identities); }
                @Override public TokenStatus status(Binding binding, String authorization, String subject) {
                    return TokenStatus.ACTIVE;
                }
            });
            context.getBeanFactory().registerSingleton("authorizedFixtureAssignments", (SellingScopeAssignments)
                    () -> Optional.of(new SellingScopeAssignments.Snapshot(assignments.get())));
            if (checkout != null) context.getBeanFactory().registerSingleton("trustedCheckoutFixture", checkout);
            for (int index=0;index<providers;index++) {
                context.getBeanFactory().registerSingleton("authorizedFixtureFacts"+index, (OutboxCreationFactsProvider) (aggregate, id) -> {
                    factCalls.incrementAndGet();
                    if (!"order".equals(aggregate)) throw new IllegalStateException("Unexpected fixture aggregate");
                    if (factMode.get().equals("do-not-requery")) throw new IllegalStateException("Projection retry must use durable facts");
                    var saved = context.getBeanFactory().getBean(OrderRepository.class).findById(Long.parseLong(id)).orElseThrow();
                    if (factMode.get().equals("null")) return null;
                    String channel = switch (factMode.get()) {
                        case "channel" -> "CRC";
                        case "missing-channel" -> null;
                        default -> saved.getChannel();
                    };
                    String pinnedTenant = context.getBeanFactory().getBean(JdbcTemplate.class).queryForObject(
                            "SELECT tenant_id FROM order_ownership WHERE order_id=?", String.class, saved.getId());
                    return new OutboxCreationFacts(factMode.get().equals("tenant") ? OTHER_TENANT.value() : pinnedTenant,
                            "commerce", saved.getVersion() + (factMode.get().equals("version") ? 1 : 0),
                            "explicit-fixture-origin-trace", RELEASE, null,
                            channel, null, saved.getOrderNo());
                });
            }
        });
        return application.run(arguments);
    }

    private static String[] runtimeArguments(String role) {
        return new String[]{"--CE_COMMERCE_ROLE="+role, "--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url="+mysql.getJdbcUrl(), "--spring.datasource.username="+mysql.getUsername(),
                "--spring.datasource.password="+mysql.getPassword(), "--spring.rabbitmq.host="+rabbit.getHost(),
                "--spring.rabbitmq.port="+rabbit.getAmqpPort(), "--spring.rabbitmq.username="+rabbit.getAdminUsername(),
                "--spring.rabbitmq.password="+rabbit.getAdminPassword(), "--spring.elasticsearch.uris=http://127.0.0.1:1"};
    }
    private static Caller serviceCaller(ConfigurableApplicationContext context) {
        return authenticate(context, SCOPE.tenantId(), Kind.SERVICE);
    }

    private static String audience(TenantId tenant, Kind kind) {
        return tenant.value() + "-" + kind.name();
    }

    private static Caller authenticate(ConfigurableApplicationContext context, TenantId tenant, Kind kind) {
        return context.getBean(CommerceIdentityVerifier.class).authenticate(bearer(tenant, kind), tenant, kind);
    }

    private static String bearer(TenantId tenant, Kind kind) {
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience(tenant, kind)).subject("projection-fixture")
                        .jwtID(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(90))).build());
        try {
            token.sign(new RSASSASigner(signingKey));
        } catch (JOSEException failure) {
            throw new AssertionError("Could not sign fixture identity", failure);
        }
        return "Bearer " + token.serialize();
    }

    private static Order draft() {
        var order = new Order(); order.setOrderNo("PROJECTION-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        order.setStatus("DRAFT"); order.setChannel("WEB"); order.setGuest(false); order.setDraftOrder(true);
        order.setTotalAmount(new BigDecimal("12.34")); order.setCurrency("CNY");
        return order;
    }
    private void assertEmpty() {
        for (String table: List.of("orders","order_ownership","outbox_events")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table, Integer.class)).as(table).isZero();
        }
    }
    private static void await(BooleanSupplier condition) {
        long end=System.nanoTime()+Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime()<end) {
            try { Thread.sleep(20); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
