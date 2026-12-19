package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class InboxProcessorTest {

    private InboxProcessor inboxProcessor;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;MODE=MySQL");
        ds.setUsername("sa");
        ds.setPassword("");

        PlatformTransactionManager txManager = new DataSourceTransactionManager(ds);
        inboxProcessor = new InboxProcessor(ds, txManager);
        jdbc = new JdbcTemplate(ds);

        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS consumed_events (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                event_id VARCHAR(64) NOT NULL,
                tenant_id VARCHAR(64) NOT NULL,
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

    @Test
    void unrelatedTransactionCannotAutocommitAnInboxReservation() {
        var other = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID(), "sa", "");
        var processor = new InboxProcessor(jdbc.getDataSource(), new DataSourceTransactionManager(other));
        var event = buildEvent("order.created", "1");
        var called = new AtomicBoolean();
        assertThrows(IllegalStateException.class, () -> processor.consume("orders", "order.created", event, ignored -> {
            called.set(true);
            throw new IllegalStateException("handler failure");
        }));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
        assertFalse(called.get());
        assertEquals(InboxProcessor.Outcome.APPLIED, inboxProcessor.consume("orders", "order.created", event, ignored -> {}));
    }

    @Test
    void synchronizedAutoCommitConnectionDoesNotProveParticipation() {
        var other = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID(), "sa", "");
        var manager = new DataSourceTransactionManager(other);
        var processor = new InboxProcessor(jdbc.getDataSource(), manager);
        var caller = new org.springframework.transaction.support.TransactionTemplate(manager);
        var event = buildEvent("order.created", "1");
        assertThrows(IllegalStateException.class, () -> caller.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT 1", Integer.class);
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager
                    .hasResource(jdbc.getDataSource()));
            processor.consume("orders", "order.created", event, ignored -> fail("auto-commit handler"));
        }));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
    }

    @Test
    void synchronizedManualCommitConnectionIsNotOwnedByTheBusinessManager() {
        var own = (DriverManagerDataSource) jdbc.getDataSource();
        var secondary = new DriverManagerDataSource(own.getUrl(), own.getUsername(), own.getPassword()) {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setAutoCommit(false);
                return connection;
            }
        };
        var other = new JdbcTemplate(secondary);
        var manager = new DataSourceTransactionManager(own);
        var outer = new org.springframework.transaction.support.TransactionTemplate(manager);
        var wrong = new InboxProcessor(secondary, manager);
        var event = buildEvent("order.created", "1");
        var called = new AtomicBoolean();
        assertThrows(IllegalStateException.class, () -> outer.executeWithoutResult(status -> {
            other.queryForObject("SELECT 1", Integer.class);
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(secondary));
            wrong.consume("orders", "order.created", event, ignored -> called.set(true));
        }));
        assertFalse(called.get());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
        assertEquals(InboxProcessor.Outcome.APPLIED, inboxProcessor.consume("orders", "order.created", event, ignored -> {}));
    }

    @Test
    void transactionAwareProxyUsesTheManagersActualTarget() {
        var source = jdbc.getDataSource();
        var proxy = new org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy(source);
        var processor = new InboxProcessor(proxy, new DataSourceTransactionManager(source));
        var event = buildEvent("order.created", "1");
        assertEquals(InboxProcessor.Outcome.APPLIED, processor.consume("orders", "order.created", event, ignored -> {}));
        assertEquals(InboxProcessor.Outcome.DUPLICATE, inboxProcessor.consume("orders", "order.created", event,
                ignored -> fail("duplicate")));
    }

    @Test
    void readOnlyCallerIsRejectedBeforeTheHandlerOrFirstWrite() {
        var caller = new org.springframework.transaction.support.TransactionTemplate(
                new DataSourceTransactionManager(jdbc.getDataSource()));
        caller.setReadOnly(true);
        var event = buildEvent("order.created", "1");
        assertThrows(IllegalStateException.class, () -> caller.execute(status ->
                inboxProcessor.consume("orders", "order.created", event, ignored -> fail("read-only handler"))));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
    }

    @Test
    void consume_applied_newEvent() {
        CloudEvent event = buildEvent("order.created", "0");
        AtomicBoolean handled = new AtomicBoolean(false);

        InboxProcessor.Outcome outcome = inboxProcessor.consume(
            "test-handler", "order.created", event, (InboxProcessor.Handler) ev -> handled.set(true));

        assertEquals(InboxProcessor.Outcome.APPLIED, outcome);
        assertTrue(handled.get());

        String dbOutcome = jdbc.queryForObject(
            "SELECT outcome FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            String.class, event.getId(), "test-handler");
        assertEquals("APPLIED", dbOutcome);
    }

    @Test
    void consume_duplicate_existingEvent() {
        CloudEvent event = buildEvent("order.created", "0");

        // First consumption
        inboxProcessor.consume("test-handler", "order.created", event,
            (InboxProcessor.Handler) ev -> {});

        // Second consumption — should be duplicate
        InboxProcessor.Outcome outcome = inboxProcessor.consume(
            "test-handler", "order.created", event,
            (InboxProcessor.Handler) ev -> fail("Should not handle duplicate"));

        assertEquals(InboxProcessor.Outcome.DUPLICATE, outcome);
    }

    @Test
    void consume_stale_oldVersion() {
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
    }

    @Test
    void consume_applied_nextVersion() {
        // Version 5
        CloudEvent v5 = buildEvent("order.updated", "5");
        inboxProcessor.consume("test-handler", "order.updated", v5,
            (InboxProcessor.Handler) ev -> {});

        // Version 10 — should apply
        CloudEvent v10 = buildEvent("order.updated", "10");
        AtomicBoolean handled = new AtomicBoolean(false);
        InboxProcessor.Outcome outcome = inboxProcessor.consume(
            "test-handler", "order.updated", v10,
            (InboxProcessor.Handler) ev -> handled.set(true));

        assertEquals(InboxProcessor.Outcome.APPLIED, outcome);
        assertTrue(handled.get());

        Long latest = jdbc.queryForObject(
            "SELECT last_version FROM inbox_aggregate_versions " +
            "WHERE tenant_id = ? AND consumer_name = ? AND aggregate_source = ? AND aggregate_id = ?",
            Long.class, "tenant-1", "test-handler", "/Order", "ORD-001");
        assertEquals(10L, latest);
    }

    @Test
    void consume_failed_handlerThrows() {
        CloudEvent event = buildEvent("order.created", "0");

        assertThrows(RuntimeException.class, () ->
            inboxProcessor.consume("test-handler", "order.created", event,
                (InboxProcessor.Handler) ev -> { throw new RuntimeException("boom"); })
        );

        // Note: when handler throws, the TransactionTemplate rolls back,
        // so the consumed_events record is also rolled back. This is expected
        // behaviour — the event remains un-consumed and can be retried.
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM consumed_events WHERE event_id = ? AND handler_name = ?",
            Integer.class, event.getId(), "test-handler");
        assertEquals(0, count, "Record should be rolled back on handler failure");
    }

    @Test
    void consume_validatesEventTypeMismatch() {
        CloudEvent event = buildEvent("order.created", "0");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
            inboxProcessor.consume("test-handler", "order.updated", event,
                (InboxProcessor.Handler) ev -> {})
        );
        assertTrue(ex.getMessage().contains("Event type mismatch"));
    }

    @Test
    void integrityViolationIsNeverEvidenceOfDuplicateConsumption() {
        jdbc.execute("ALTER TABLE consumed_events ADD CONSTRAINT reject_type CHECK(event_type <> 'order.created')");
        var event = buildEvent("order.created", "0");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () ->
                inboxProcessor.consume("consumer", event.getType(), event, ignored -> fail("handler ran")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
    }

    @Test
    void incompleteHistoryAndConflictingPayloadCannotAcknowledgeAnEvent() {
        var event = CloudEventBuilder.from(buildEvent("order.created", "0")).withData(new byte[]{1, 2}).build();
        inboxProcessor.consume("consumer", event.getType(), event, ignored -> {});
        var replay = CloudEventBuilder.from(event).withData(new byte[]{1, 2}).build();
        assertEquals(InboxProcessor.Outcome.DUPLICATE,
                inboxProcessor.consume("consumer", event.getType(), replay, ignored -> fail()));
        var altered = CloudEventBuilder.from(event).withData(new byte[]{1, 3}).build();
        assertThrows(InvalidInboxEventException.class, () ->
                inboxProcessor.consume("consumer", event.getType(), altered, ignored -> fail()));
        jdbc.update("UPDATE consumed_events SET outcome='PENDING'");
        assertThrows(InboxReconciliationRequiredException.class, () ->
                inboxProcessor.consume("consumer", event.getType(), event, ignored -> fail()));
    }

    @Test
    void invalidVersionsOrMissingIdentityNeverBypassOrdering() {
        var event = buildEvent("order.created", "1");
        for (var invalid : java.util.List.of(buildEvent("order.created", null), buildEvent("order.created", "-1"),
                buildEvent("order.created", "9223372036854775808"), buildEvent("order.created", "01"),
                CloudEventBuilder.from(event).withSubject(null).build(),
                CloudEventBuilder.from(event).withExtension("tenantid", "default").build())) {
            assertThrows(InvalidInboxEventException.class, () ->
                    inboxProcessor.consume("consumer", event.getType(), invalid, ignored -> fail()));
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events", Integer.class));
    }

    @Test
    void failedBusinessWriteRollsBackAndOriginalIdRecoversBeforeStaleAndNextVersions() {
        jdbc.execute("CREATE TABLE projection (amount BIGINT NOT NULL)");
        jdbc.update("INSERT INTO projection VALUES (0)");
        var event = buildEvent("order.updated", "12");
        InboxProcessor.Handler write = e -> jdbc.update("UPDATE projection SET amount=?",
                Long.valueOf(e.getExtension("aggregateversion").toString()));
        assertThrows(IllegalStateException.class, () -> inboxProcessor.consume("projection", event.getType(), event, e -> {
            write.handle(e);
            throw new java.io.IOException("fixture");
        }));
        assertEquals(0L, jdbc.queryForObject("SELECT amount FROM projection", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
        assertEquals(InboxProcessor.Outcome.APPLIED, inboxProcessor.consume("projection", event.getType(), event, write));
        for (String version : java.util.List.of("11", "12")) {
            assertEquals(InboxProcessor.Outcome.STALE, inboxProcessor.consume("projection", event.getType(),
                    buildEvent(event.getType(), version), ignored -> fail()));
        }
        var next = buildEvent(event.getType(), "13");
        assertEquals(InboxProcessor.Outcome.APPLIED, inboxProcessor.consume("projection", event.getType(), next, write));
        assertEquals(13L, jdbc.queryForObject("SELECT amount FROM projection", Long.class));
        assertEquals(13L, jdbc.queryForObject("SELECT last_version FROM inbox_aggregate_versions", Long.class));
        assertEquals(next.getId(), jdbc.queryForObject("SELECT last_event_id FROM inbox_aggregate_versions", String.class));
    }

    @Test
    void concurrentDuplicateIsAppliedOnceAndAnotherConsumerCanCommitIndependently() throws Exception {
        var event = buildEvent("order.updated", "0");
        jdbc.execute("CREATE TABLE effects (consumer VARCHAR(30) NOT NULL)");
        var start = new CountDownLatch(1);
        var ready = new CountDownLatch(4);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var results = new java.util.ArrayList<java.util.concurrent.Future<InboxProcessor.Outcome>>();
            for (int i = 0; i < 4; i++) {
                String name = i == 3 ? "other" : "primary";
                results.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return inboxProcessor.consume(name, event.getType(), event, ignored ->
                            jdbc.update("INSERT INTO effects VALUES (?)", name));
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            var outcomes = new java.util.ArrayList<InboxProcessor.Outcome>();
            for (var result : results) outcomes.add(result.get(10, TimeUnit.SECONDS));
            assertEquals(2, java.util.Collections.frequency(outcomes, InboxProcessor.Outcome.APPLIED));
            assertEquals(2, java.util.Collections.frequency(outcomes, InboxProcessor.Outcome.DUPLICATE));
            assertEquals(java.util.List.of("other", "primary"),
                    jdbc.queryForList("SELECT consumer FROM effects ORDER BY consumer", String.class));
            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM inbox_aggregate_versions", Integer.class));
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void rollbackOfOuterTransactionLeavesNoReceiptOrCursor() {
        var event = buildEvent("order.updated", "1");
        var manager = new DataSourceTransactionManager(jdbc.getDataSource());
        jdbc.execute("CREATE TABLE effects (amount BIGINT NOT NULL)");
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(status -> {
            inboxProcessor.consume("consumer", event.getType(), event,
                    ignored -> jdbc.update("INSERT INTO effects VALUES (1)"));
            status.setRollbackOnly();
        });
        for (String table : java.util.List.of("effects", "consumed_events", "inbox_aggregate_versions")) {
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        }
    }

    private CloudEvent buildEvent(String type, String aggregateVersion) {
        CloudEventBuilder builder = CloudEventBuilder.v1()
            .withId(UUID.randomUUID().toString())
            .withSource(URI.create("/Order"))
            .withType(type)
            .withExtension("tenantid", "tenant-1")
            .withSubject("ORD-001");
        if (aggregateVersion != null) {
            builder.withExtension("aggregateversion", aggregateVersion);
        }
        return builder.build();
    }
}
