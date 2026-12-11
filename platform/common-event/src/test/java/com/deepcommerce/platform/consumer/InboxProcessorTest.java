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
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class InboxProcessorTest {

    private InboxProcessor inboxProcessor;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl("jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=MySQL");
        ds.setUsername("sa");
        ds.setPassword("");

        PlatformTransactionManager txManager = new DataSourceTransactionManager(ds);
        inboxProcessor = new InboxProcessor(ds, txManager);
        jdbc = new JdbcTemplate(ds);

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

    @Test
    void consume_applied_newEvent() {
        CloudEvent event = buildEvent("order.created", null);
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
        CloudEvent event = buildEvent("order.created", null);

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
            Long.class, "tenant-1", "test-handler", "Order", "ORD-001");
        assertEquals(10L, latest);
    }

    @Test
    void consume_failed_handlerThrows() {
        CloudEvent event = buildEvent("order.created", null);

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
        CloudEvent event = buildEvent("order.created", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
            inboxProcessor.consume("test-handler", "order.updated", event,
                (InboxProcessor.Handler) ev -> {})
        );
        assertTrue(ex.getMessage().contains("Event type mismatch"));
    }

    private CloudEvent buildEvent(String type, String aggregateVersion) {
        CloudEventBuilder builder = CloudEventBuilder.v1()
            .withId(UUID.randomUUID().toString())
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
