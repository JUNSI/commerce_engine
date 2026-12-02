package com.deepcommerce.platform.consumer;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import io.cloudevents.CloudEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeSet;
import java.util.UUID;

/** Atomic local database effects only. Remote effects need their own durable projection/Outbox boundary.
 * The aggregate cursor is monotonic; accepting a newer snapshot does not prove delivery of missing deltas. */
@Component
public class InboxProcessor {
    public enum Outcome { APPLIED, DUPLICATE, STALE }
    @FunctionalInterface
    public interface Handler { void handle(CloudEvent event) throws Exception; }

    private record Facts(String tenant, String consumer, String eventId, String eventType,
                         String source, String aggregate, long version, String fingerprint) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public InboxProcessor(DataSource dataSource, PlatformTransactionManager manager) {
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(manager);
    }

    public Outcome consume(String consumer, String expectedEventType, CloudEvent event, Handler handler) {
        java.util.Objects.requireNonNull(handler, "handler");
        var facts = validate(consumer, expectedEventType, event);
        return transaction.execute(status -> apply(facts, event, handler));
    }

    private Outcome apply(Facts facts, CloudEvent event, Handler handler) {
        // Historical rows predate tenant attribution. Their consumer and original event-ID collation remain
        // authoritative for ambiguity refusal; another consumer does not inherit a global dedupe decision.
        // This is a nonlocking lookup over preserved migration history, avoiding gap locks that would block
        // unrelated new tenant keys. New processing below never creates unscoped rows.
        if (jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events USE INDEX(idx_inbox_legacy_scope) "
                        + "WHERE tenant_id IS NULL AND handler_name=? AND legacy_event_id=?", Integer.class,
                facts.consumer, facts.eventId) != 0) {
            throw new InboxReconciliationRequiredException("Unresolved historical Inbox consumption requires explicit tenant reconciliation");
        }
        var token = UUID.randomUUID().toString();
        // The compound unique key waits for an in-flight owner. No side effect can precede this durable lock.
        jdbc.update("INSERT INTO consumed_events(tenant_id,handler_name,event_id,event_type,aggregate_source,"
                        + "aggregate_id,aggregate_version,event_fingerprint,processing_token,outcome) "
                        + "VALUES(?,?,?,?,?,?,?,?,?,'PENDING') ON DUPLICATE KEY UPDATE id=id",
                facts.tenant, facts.consumer, facts.eventId, facts.eventType, facts.source, facts.aggregate,
                facts.version, facts.fingerprint, token);
        var row = jdbc.queryForMap("SELECT event_fingerprint,processing_token,outcome FROM consumed_events "
                + "WHERE tenant_id=? AND handler_name=? AND event_id=? FOR UPDATE", facts.tenant, facts.consumer, facts.eventId);
        if (!facts.fingerprint.equals(row.get("event_fingerprint"))) {
            throw new InvalidInboxEventException("Inbox event ID was reused with a different envelope");
        }
        if (!token.equals(row.get("processing_token"))) {
            if (!"APPLIED".equals(row.get("outcome")) && !"STALE".equals(row.get("outcome"))) {
                throw new InboxReconciliationRequiredException("Inbox record has an unverifiable completion state");
            }
            return Outcome.DUPLICATE;
        }
        jdbc.update("INSERT INTO inbox_aggregate_versions(tenant_id,consumer_name,aggregate_source,aggregate_id) "
                + "VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE consumer_name=consumer_name",
                facts.tenant, facts.consumer, facts.source, facts.aggregate);
        var cursor = jdbc.queryForMap("SELECT last_version FROM inbox_aggregate_versions "
                + "WHERE tenant_id=? AND consumer_name=? AND aggregate_source=? AND aggregate_id=? FOR UPDATE",
                facts.tenant, facts.consumer, facts.source, facts.aggregate);
        var previous = (Number) cursor.get("last_version");
        if (previous != null && facts.version <= previous.longValue()) {
            complete(facts, "STALE");
            return Outcome.STALE;
        }
        try {
            handler.handle(event);
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Inbox handler failed; retry with the original event ID", failure);
        }
        jdbc.update("UPDATE inbox_aggregate_versions SET last_version=?,last_event_id=? "
                + "WHERE tenant_id=? AND consumer_name=? AND aggregate_source=? AND aggregate_id=?",
                facts.version, facts.eventId, facts.tenant, facts.consumer, facts.source, facts.aggregate);
        complete(facts, "APPLIED");
        return Outcome.APPLIED;
    }

    private void complete(Facts facts, String outcome) {
        if (jdbc.update("UPDATE consumed_events SET outcome=? WHERE tenant_id=? AND handler_name=? AND event_id=?",
                outcome, facts.tenant, facts.consumer, facts.eventId) != 1) {
            throw new IllegalStateException("Inbox completion did not update the locked record");
        }
    }

    private static Facts validate(String consumer, String expectedType, CloudEvent event) {
        java.util.Objects.requireNonNull(event, "event");
        requiredCanonical(consumer, "consumer", 128);
        required(event.getId(), "event ID", 64);
        requiredCanonical(expectedType, "expected event type", 128);
        if (!expectedType.equals(event.getType())) throw new InvalidInboxEventException("Unexpected Inbox event type");
        if (!(event.getExtension(CloudEventUtils.EXT_TENANT_ID) instanceof String tenantValue)) {
            throw new InvalidInboxEventException("Inbox tenant must be a string");
        }
        TenantId tenant;
        try { tenant = new TenantId(tenantValue); }
        catch (IllegalArgumentException invalid) { throw new InvalidInboxEventException(invalid.getMessage(), invalid); }
        var source = event.getSource() == null ? null : event.getSource().toString();
        required(source, "aggregate source", 256);
        required(event.getSubject(), "aggregate ID", 128);
        var versionText = CloudEventUtils.readString(event, CloudEventUtils.EXT_AGGREGATE_VERSION).orElse(null);
        if (versionText == null || !versionText.matches("0|[1-9][0-9]{0,18}")) {
            throw new InvalidInboxEventException("Explicit nonnegative aggregate version is required");
        }
        long version;
        try { version = Long.parseLong(versionText); }
        catch (NumberFormatException invalid) { throw new InvalidInboxEventException("Aggregate version exceeds supported range", invalid); }
        return new Facts(tenant.value(), consumer, event.getId(), event.getType(), source, event.getSubject(), version, fingerprint(event));
    }

    private static void requiredCanonical(String value, String name, int maximum) {
        required(value, name, maximum);
        if (!value.equals(value.strip())) {
            throw new InvalidInboxEventException("Inbox " + name + " must have no surrounding whitespace");
        }
    }

    private static void required(String value, String name, int maximum) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > maximum) {
            throw new InvalidInboxEventException("Inbox " + name + " is required and must fit " + maximum + " characters");
        }
    }

    private static String fingerprint(CloudEvent event) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Object value : new Object[]{event.getSpecVersion(), event.getId(), event.getType(), event.getSource(),
                    event.getSubject(), event.getTime(), event.getDataContentType(), event.getDataSchema()}) {
                update(digest, value == null ? null : value.toString().getBytes(StandardCharsets.UTF_8));
            }
            for (String name : new TreeSet<>(event.getExtensionNames())) {
                update(digest, name.getBytes(StandardCharsets.UTF_8));
                update(digest, String.valueOf(event.getExtension(name)).getBytes(StandardCharsets.UTF_8));
            }
            update(digest, event.getData() == null ? null : event.getData().toBytes());
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static void update(MessageDigest digest, byte[] value) {
        digest.update(ByteBuffer.allocate(4).putInt(value == null ? -1 : value.length).array());
        if (value != null) digest.update(value);
    }
}
