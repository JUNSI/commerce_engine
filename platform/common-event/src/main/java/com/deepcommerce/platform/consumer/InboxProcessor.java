package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;

@Slf4j
@Component
public class InboxProcessor {

    public enum Outcome { APPLIED, DUPLICATE, STALE, FAILED }

    @FunctionalInterface
    public interface Handler { void handle(CloudEvent event) throws Exception; }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public InboxProcessor(DataSource dataSource, PlatformTransactionManager manager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.transaction = new TransactionTemplate(manager);
    }

    public Outcome consume(String handlerName, String eventType, CloudEvent event, Handler handler) {
        Facts facts = validate(handlerName, eventType, event);
        return transaction.execute(status -> apply(facts, event, handler));
    }

    /** Legacy overload for backward compatibility. */
    public void consume(String handlerName, String eventType, CloudEvent event, Consumer<CloudEvent> handler) {
        consume(handlerName, eventType, event, (Handler) handler::accept);
    }

    private Facts validate(String handlerName, String eventType, CloudEvent event) {
        if (handlerName == null || handlerName.isBlank()) {
            throw new IllegalArgumentException("handlerName is required");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType is required");
        }
        if (event == null) {
            throw new IllegalArgumentException("event is required");
        }
        if (!eventType.equals(event.getType())) {
            throw new IllegalArgumentException(
                "Event type mismatch: expected=" + eventType + ", actual=" + event.getType());
        }
        String tenantId = readExtension(event, "tenantid");
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("Event tenantid extension is required");
        }
        return new Facts(
            event.getId(),
            tenantId,
            eventType,
            readExtension(event, "aggregatetype"),
            readExtension(event, "aggregateid"),
            readLongExtension(event, "aggregateversion"),
            sha256Fingerprint(event),
            handlerName
        );
    }

    private Outcome apply(Facts facts, CloudEvent event, Handler handler) {
        String eventId = facts.eventId();
        String tenantId = facts.tenantId();
        String aggregateSource = facts.aggregateSource();
        String aggregateId = facts.aggregateId();
        Long aggregateVersion = facts.aggregateVersion();
        String fingerprint = facts.fingerprint();

        // 1. Idempotent insert — history compatibility via unique constraint
        try {
            jdbc.update(
                "INSERT INTO consumed_events (event_id, tenant_id, event_type, handler_name, " +
                "event_fingerprint, aggregate_source, aggregate_id, aggregate_version, outcome, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', CURRENT_TIMESTAMP)",
                eventId, tenantId, facts.eventType(), facts.handlerName(),
                fingerprint, aggregateSource, aggregateId, aggregateVersion
            );
        } catch (DataIntegrityViolationException e) {
            log.debug("Inbox duplicate via constraint: eventId={}, handler={}", eventId, facts.handlerName());
            return Outcome.DUPLICATE;
        }

        // 2. Aggregate version check with pessimistic lock (FOR UPDATE)
        if (aggregateVersion != null && aggregateSource != null && aggregateId != null) {
            Long latestVersion = null;
            try {
                latestVersion = jdbc.queryForObject(
                    "SELECT last_version FROM inbox_aggregate_versions " +
                    "WHERE tenant_id = ? AND consumer_name = ? AND aggregate_source = ? AND aggregate_id = ? " +
                    "FOR UPDATE",
                    Long.class, tenantId, facts.handlerName(), aggregateSource, aggregateId
                );
            } catch (EmptyResultDataAccessException e) {
                // No record yet — first event for this aggregate
                latestVersion = null;
            }

            if (latestVersion != null && aggregateVersion <= latestVersion) {
                jdbc.update(
                    "UPDATE consumed_events SET outcome = 'STALE' " +
                    "WHERE tenant_id = ? AND handler_name = ? AND event_id = ?",
                    tenantId, facts.handlerName(), eventId
                );
                log.warn("Inbox stale event: eventId={}, version={} <= latest={}",
                    eventId, aggregateVersion, latestVersion);
                return Outcome.STALE;
            }
        }

        // 3. Execute business handler
        try {
            handler.handle(event);
        } catch (Exception e) {
            jdbc.update(
                "UPDATE consumed_events SET outcome = 'FAILED' " +
                "WHERE tenant_id = ? AND handler_name = ? AND event_id = ?",
                tenantId, facts.handlerName(), eventId
            );
            log.error("Inbox failed: eventId={}, handler={}", eventId, facts.handlerName(), e);
            throw new RuntimeException(e);
        }

        // 4. Mark APPLIED
        jdbc.update(
            "UPDATE consumed_events SET outcome = 'APPLIED' " +
            "WHERE tenant_id = ? AND handler_name = ? AND event_id = ?",
            tenantId, facts.handlerName(), eventId
        );
        log.debug("Inbox applied: eventId={}, handler={}", eventId, facts.handlerName());

        // 5. Update aggregate version tracking
        if (aggregateVersion != null && aggregateSource != null && aggregateId != null) {
            int updated = jdbc.update(
                "UPDATE inbox_aggregate_versions " +
                "SET last_version = ?, last_event_id = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE tenant_id = ? AND consumer_name = ? AND aggregate_source = ? AND aggregate_id = ?",
                aggregateVersion, eventId, tenantId, facts.handlerName(), aggregateSource, aggregateId
            );
            if (updated == 0) {
                jdbc.update(
                    "INSERT INTO inbox_aggregate_versions " +
                    "(tenant_id, consumer_name, aggregate_source, aggregate_id, last_version, last_event_id, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    tenantId, facts.handlerName(), aggregateSource, aggregateId, aggregateVersion, eventId
                );
            }
        }

        return Outcome.APPLIED;
    }

    private String readExtension(CloudEvent event, String name) {
        Object val = event.getExtension(name);
        return val != null ? val.toString() : null;
    }

    private Long readLongExtension(CloudEvent event, String name) {
        Object val = event.getExtension(name);
        if (val == null) return null;
        try {
            return Long.parseLong(val.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String sha256Fingerprint(CloudEvent event) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String raw = event.getType() + "|" + event.getSource() + "|" + event.getData();
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private record Facts(
        String eventId,
        String tenantId,
        String eventType,
        String aggregateSource,
        String aggregateId,
        Long aggregateVersion,
        String fingerprint,
        String handlerName
    ) {}
}
