package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Inbox atomicity integration test using Testcontainers + MySQL.
 * Validates: concurrent duplicate rejection, out-of-order event rejection,
 * fingerprint mismatch rejection, rollback and retry, version sequence.
 */
@Testcontainers
@Tag("docker")
class InboxAtomicityMySqlTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
        .withDatabaseName("ce_test")
        .withUsername("test")
        .withPassword("test");

    private static InboxProcessor inboxProcessor;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setUrl(mysql.getJdbcUrl());
        ds.setUsername(mysql.getUsername());
        ds.setPassword(mysql.getPassword());

        PlatformTransactionManager txManager = new DataSourceTransactionManager(ds);
        inboxProcessor = new InboxProcessor(ds, txManager);
        jdbc = new JdbcTemplate(ds);
    }

    @BeforeEach
    void initSchema() {
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS consumed_events (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                event_id VARCHAR(64) NOT NULL,
                tenant_id VARCHAR(64),
                event_type VARCHAR(128) NOT NULL,
                handler_name VARCHAR(128) NOT NULL,
                event_fingerprint VARCHAR(64),
                aggregate_source VARCHAR(128),
                aggregate_id VARCHAR(128),
                aggregate_version BIGINT,
                processing_token VARCHAR(64),
                outcome VARCHAR(16) DEFAULT 'PENDING',
                created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                UNIQUE (tenant_id, handler_name, event_id)
            )
            """);

        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS inbox_aggregate_versions (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                tenant_id VARCHAR(64) NOT NULL,
                consumer_name VARCHAR(128) NOT NULL,
                aggregate_source VARCHAR(128) NOT NULL,
                aggregate_id VARCHAR(128) NOT NULL,
                last_version BIGINT NOT NULL DEFAULT 0,
                last_event_id VARCHAR(64),
                updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                UNIQUE (tenant_id, consumer_name, aggregate_source, aggregate_id)
            )
            """);
    }

    @AfterEach
    void cleanTables() {
        jdbc.execute("TRUNCATE TABLE consumed_events");
        jdbc.execute("TRUNCATE TABLE inbox_aggregate_versions");
    }

    @Test
    @DisplayName("Concurrent duplicate consumers should result in exactly one APPLIED outcome")
    void concurrentDuplicateConsumption_isAtomic() throws InterruptedException {
        CloudEvent event = buildEvent("order.created", null);
        int threadCount = 10;
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger appliedCount = new AtomicInteger(0);
        AtomicInteger duplicateCount = new AtomicInteger(0);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    InboxProcessor.Outcome outcome = inboxProcessor.consume(
                        "test-handler", "order.created", event,
                        (InboxProcessor.Handler) ev -> { /* business side effect */ });
                    if (outcome == InboxProcessor.Outcome.APPLIED) {
                        appliedCount.incrementAndGet();
                    } else if (outcome == InboxProcessor.Outcome.DUPLICATE) {
                        duplicateCount.incrementAndGet();
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS), "All threads should complete");
        executor.shutdown();

        // Exactly one APPLIED, rest are DUPLICATE
        assertEquals(1, appliedCount.get(), "Only one thread should get APPLIED");
        assertEquals(threadCount - 1, duplicateCount.get(), "Rest should be DUPLICATE");

        // Database verification: exactly one record with APPLIED outcome
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ? AND outcome = 'APPLIED'",
            Integer.class, event.getId(), "test-handler");
        assertEquals(1, count, "Database should contain exactly one APPLIED record");

        // Total records for this event should be exactly 1 (idempotent insert)
        Integer total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            Integer.class, event.getId(), "test-handler");
        assertEquals(1, total, "Database should contain exactly one record for this event");
    }

    @Test
    @DisplayName("Out-of-order aggregate version should be rejected as STALE")
    void outOfOrderVersion_isRejected() {
        // Seed aggregate version 10
        CloudEvent firstEvent = buildEvent("order.updated", "10");
        inboxProcessor.consume("test-handler", "order.updated", firstEvent,
            (InboxProcessor.Handler) ev -> {});

        // Now send version 5 — should be stale
        CloudEvent staleEvent = buildEvent("order.updated", "5");
        InboxProcessor.Outcome outcome = inboxProcessor.consume(
            "test-handler", "order.updated", staleEvent,
            (InboxProcessor.Handler) ev -> fail("Should not handle stale"));

        assertEquals(InboxProcessor.Outcome.STALE, outcome);

        String dbOutcome = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, staleEvent.getId(), "test-handler");
        assertEquals("STALE", dbOutcome);

        // Aggregate version cursor should remain at 10
        Long latest = jdbc.queryForObject(
            "SELECT last_version FROM inbox_aggregate_versions " +
            "WHERE tenant_id = ? AND consumer_name = ? AND aggregate_source = ? AND aggregate_id = ?",
            Long.class, "tenant-1", "test-handler", "Order", "ORD-001");
        assertEquals(10L, latest);
    }

    @Test
    @DisplayName("Fingerprint mismatch on existing event should be rejected as DUPLICATE")
    void fingerprintMismatch_isRejected() {
        CloudEvent event = buildEvent("order.created", null);

        // First consumption
        inboxProcessor.consume("test-handler", "order.created", event,
            (InboxProcessor.Handler) ev -> {});

        // Same event ID but tampered payload — different fingerprint
        CloudEvent tamperedEvent = CloudEventBuilder.v1()
            .withId(event.getId()) // same ID
            .withSource(URI.create("/Order"))
            .withType("order.created")
            .withExtension("tenantid", "tenant-1")
            .withExtension("aggregatetype", "Order")
            .withExtension("aggregateid", "ORD-001")
            .withData("{\"tampered\": true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) // different payload → different fingerprint
            .build();

        InboxProcessor.Outcome outcome = inboxProcessor.consume(
            "test-handler", "order.created", tamperedEvent,
            (InboxProcessor.Handler) ev -> fail("Should not handle fingerprint mismatch"));

        assertEquals(InboxProcessor.Outcome.DUPLICATE, outcome,
            "Same event_id with different fingerprint should be rejected as DUPLICATE");

        // Original fingerprint should be preserved
        String originalFingerprint = jdbc.queryForObject(
            "SELECT event_fingerprint FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, event.getId(), "test-handler");
        assertNotNull(originalFingerprint);

        // No second record should exist
        Integer total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            Integer.class, event.getId(), "test-handler");
        assertEquals(1, total);
    }

    @Test
    @DisplayName("Handler failure rolls back and retry succeeds without duplicate side effects")
    void rollbackAndRetry_succeedsWithoutDuplicate() {
        CloudEvent event = buildEvent("order.created", null);
        AtomicInteger sideEffectCount = new AtomicInteger(0);

        // First attempt: handler throws
        RuntimeException firstError = assertThrows(RuntimeException.class, () ->
            inboxProcessor.consume("test-handler", "order.created", event,
                (InboxProcessor.Handler) ev -> {
                    sideEffectCount.incrementAndGet();
                    throw new RuntimeException("simulated failure");
                })
        );
        assertTrue(firstError.getMessage().contains("simulated failure"));

        // Transaction rolled back — no record in consumed_events
        Integer countAfterFailure = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            Integer.class, event.getId(), "test-handler");
        assertEquals(0, countAfterFailure, "Record should be rolled back on handler failure");

        // Side effect count should be 1 (handler was invoked before throwing)
        assertEquals(1, sideEffectCount.get());

        // Retry: handler succeeds
        InboxProcessor.Outcome retryOutcome = inboxProcessor.consume(
            "test-handler", "order.created", event,
            (InboxProcessor.Handler) ev -> sideEffectCount.incrementAndGet());

        assertEquals(InboxProcessor.Outcome.APPLIED, retryOutcome);

        // Side effect should be exactly 2 (first attempt + retry)
        assertEquals(2, sideEffectCount.get(), "Side effect should occur exactly twice: once on failed attempt, once on retry");

        // Database should now show APPLIED
        String dbOutcome = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, event.getId(), "test-handler");
        assertEquals("APPLIED", dbOutcome);
    }

    @Test
    @DisplayName("Version sequence v12→v11→another v12→v13 advances cursor correctly")
    void versionSequence_advancesCorrectly() {
        String handler = "seq-handler";

        // v12 arrives first
        CloudEvent v12a = buildEventWithId("order.updated", "12", "evt-v12a");
        InboxProcessor.Outcome o1 = inboxProcessor.consume(handler, "order.updated", v12a,
            (InboxProcessor.Handler) ev -> {});
        assertEquals(InboxProcessor.Outcome.APPLIED, o1);

        // v11 arrives — stale (11 <= 12)
        CloudEvent v11 = buildEventWithId("order.updated", "11", "evt-v11");
        InboxProcessor.Outcome o2 = inboxProcessor.consume(handler, "order.updated", v11,
            (InboxProcessor.Handler) ev -> fail("v11 should be stale"));
        assertEquals(InboxProcessor.Outcome.STALE, o2);

        // Another v12 arrives — duplicate (same ID, or different ID but same version <= latest)
        CloudEvent v12b = buildEventWithId("order.updated", "12", "evt-v12b");
        InboxProcessor.Outcome o3 = inboxProcessor.consume(handler, "order.updated", v12b,
            (InboxProcessor.Handler) ev -> fail("duplicate v12 should not apply"));
        // Since version 12 <= latest 12, it should be STALE (not DUPLICATE because it's a different event ID)
        assertEquals(InboxProcessor.Outcome.STALE, o3,
            "Different event with same version <= current should be STALE");

        // v13 arrives — should apply
        CloudEvent v13 = buildEventWithId("order.updated", "13", "evt-v13");
        InboxProcessor.Outcome o4 = inboxProcessor.consume(handler, "order.updated", v13,
            (InboxProcessor.Handler) ev -> {});
        assertEquals(InboxProcessor.Outcome.APPLIED, o4);

        // Cursor should be at 13
        Long latest = jdbc.queryForObject(
            "SELECT last_version FROM inbox_aggregate_versions " +
            "WHERE tenant_id = ? AND consumer_name = ? AND aggregate_source = ? AND aggregate_id = ?",
            Long.class, "tenant-1", handler, "Order", "ORD-001");
        assertEquals(13L, latest, "Cursor should advance to 13");

        // Outcomes in database
        String o12a = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, "evt-v12a", handler);
        assertEquals("APPLIED", o12a);

        String o11 = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, "evt-v11", handler);
        assertEquals("STALE", o11);

        String o12b = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, "evt-v12b", handler);
        assertEquals("STALE", o12b);

        String o13 = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, "evt-v13", handler);
        assertEquals("APPLIED", o13);
    }

    @Test
    @DisplayName("Different consumers can independently process the same event")
    void differentConsumers_independentProcessing() {
        CloudEvent event = buildEvent("order.created", null);

        InboxProcessor.Outcome o1 = inboxProcessor.consume(
            "consumer-a", "order.created", event,
            (InboxProcessor.Handler) ev -> {});
        assertEquals(InboxProcessor.Outcome.APPLIED, o1);

        InboxProcessor.Outcome o2 = inboxProcessor.consume(
            "consumer-b", "order.created", event,
            (InboxProcessor.Handler) ev -> {});
        assertEquals(InboxProcessor.Outcome.APPLIED, o2);

        // Both should have independent records
        Integer countA = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ? AND outcome = 'APPLIED'",
            Integer.class, event.getId(), "consumer-a");
        assertEquals(1, countA);

        Integer countB = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ? AND outcome = 'APPLIED'",
            Integer.class, event.getId(), "consumer-b");
        assertEquals(1, countB);
    }

    private CloudEvent buildEvent(String type, String aggregateVersion) {
        return buildEventWithId(type, aggregateVersion, UUID.randomUUID().toString());
    }

    private CloudEvent buildEventWithId(String type, String aggregateVersion, String eventId) {
        CloudEventBuilder builder = CloudEventBuilder.v1()
            .withId(eventId)
            .withSource(URI.create("/Order"))
            .withType(type)
            .withExtension("tenantid", "tenant-1")
            .withExtension("aggregatetype", "Order")
            .withExtension("aggregateid", "ORD-001");
        if (aggregateVersion != null) {
            builder.withExtension("aggregateversion", aggregateVersion);
        }
        return builder.build();
    }
}
