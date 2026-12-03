package com.deepcommerce.apps.commerce;

import com.deepcommerce.apps.commerce.acceptance.OrderAcceptanceCommand;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource.TokenStatus;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.apps.commerce.projection.OrderSearchProjection;
import com.deepcommerce.apps.commerce.projection.OrderSearchProjectionReader;
import com.deepcommerce.order.domain.entity.Order;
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
import java.nio.file.Path;
import java.nio.file.Files;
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
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience(tenant, kind)).subject("projection-fixture")
                        .jwtID(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(90))).build());
        try {
            token.sign(new RSASSASigner(signingKey));
        } catch (JOSEException failure) {
            throw new AssertionError("Could not sign fixture identity", failure);
        }
        return context.getBean(CommerceIdentityVerifier.class).authenticate("Bearer " + token.serialize(), tenant, kind);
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
