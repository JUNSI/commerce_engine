package com.deepcommerce.platform.consumer;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.ResultSetExtractor;
import io.cloudevents.CloudEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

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
        // Spring's local transaction managers bind the target of a transaction-aware proxy.
        jdbc = new JdbcTemplate(dataSource instanceof TransactionAwareDataSourceProxy proxy
                ? proxy.getTargetDataSource() : dataSource);
        transaction = new TransactionTemplate(manager);
    }

    public Outcome consume(String consumer, String expectedEventType, CloudEvent event, Handler handler) {
        java.util.Objects.requireNonNull(handler, "handler");
        var facts = validate(consumer, expectedEventType, event);
        return transaction.execute(status -> apply(facts, event, handler));
    }

    private boolean ownsInboxDataSource() {
        var manager = transaction.getTransactionManager();
        DataSource managed;
        if (manager instanceof DataSourceTransactionManager local) managed = local.getDataSource();
        else if (manager instanceof JpaTransactionManager jpa) managed = jpa.getDataSource();
        else return false;
        // Compare Spring resource identities. Separate pools may share the URL, schema and auto-commit setting.
        return managed != null && TransactionSynchronizationUtils.unwrapResourceIfNecessary(managed)
                == TransactionSynchronizationUtils.unwrapResourceIfNecessary(jdbc.getDataSource());
    }

    private Outcome apply(Facts facts, CloudEvent event, Handler handler) {
        // A prior query can synchronize a second connection for cleanup only, even with auto-commit off.
        if (!ownsInboxDataSource() || !TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.hasResource(jdbc.getDataSource())
                || !Boolean.FALSE.equals(jdbc.execute((ConnectionCallback<Boolean>) connection -> connection.getAutoCommit()))) {
            throw new IllegalStateException("Inbox requires its own data source in a writable transaction");
        }
        // Commerce V37 forbids unscoped history. Management and Integration retain the
        // historical event-ID collation in a generated column. Check the active catalog,
        // including when the DataSource routes this transaction to a different database.
        boolean legacy = jdbc.query("SELECT tenant_id FROM consumed_events WHERE 1=0",
                (ResultSetExtractor<Boolean>) rows -> rows.getMetaData().isNullable(1)
                        != java.sql.ResultSetMetaData.columnNoNulls);
        if (legacy && jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events "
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
        if (row.get("event_fingerprint") == null || row.get("processing_token") == null) {
            throw new InboxReconciliationRequiredException("Historical event lacks proof of completion");
        }
        if (!facts.fingerprint.equals(row.get("event_fingerprint"))) {
            throw new InvalidInboxEventException("Inbox event ID was reused with a different envelope");
        }
        if (!token.equals(row.get("processing_token"))) {
            if (!"APPLIED".equals(row.get("outcome")) && !"STALE".equals(row.get("outcome"))) {
                throw new InboxReconciliationRequiredException("Inbox record has an unverifiable completion state");
            }
            return Outcome.DUPLICATE;
        }
        // Reserve the first cursor before entering the handler. Version zero is a valid first snapshot.
        jdbc.update("INSERT INTO inbox_aggregate_versions(tenant_id,consumer_name,aggregate_source,aggregate_id,last_version) "
                + "VALUES(?,?,?,?,-1) ON DUPLICATE KEY UPDATE consumer_name=consumer_name",
                facts.tenant, facts.consumer, facts.source, facts.aggregate);
        var cursor = jdbc.queryForMap("SELECT tenant_id,consumer_name,aggregate_source,aggregate_id,last_version FROM inbox_aggregate_versions "
                + "WHERE tenant_id=? AND consumer_name=? AND aggregate_source=? AND aggregate_id=? FOR UPDATE",
                facts.tenant, facts.consumer, facts.source, facts.aggregate);
        if (!facts.tenant.equals(cursor.get("tenant_id")) || !facts.consumer.equals(cursor.get("consumer_name"))
                || !facts.source.equals(cursor.get("aggregate_source")) || !facts.aggregate.equals(cursor.get("aggregate_id"))) {
            throw new InboxReconciliationRequiredException("Database collation aliases a different aggregate cursor");
        }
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
        if (jdbc.update("UPDATE inbox_aggregate_versions SET last_version=?,last_event_id=? "
                + "WHERE tenant_id=? AND consumer_name=? AND aggregate_source=? AND aggregate_id=?",
                facts.version, facts.eventId, facts.tenant, facts.consumer, facts.source, facts.aggregate) != 1) {
            throw new IllegalStateException("Inbox cursor update lost its locked row");
        }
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
        if (!expectedType.equals(event.getType())) throw new InvalidInboxEventException("Event type mismatch");
        if (!(event.getExtension(CloudEventUtils.EXT_TENANT_ID) instanceof String tenantValue)) {
            throw new InvalidInboxEventException("Inbox tenant must be a string");
        }
        requiredCanonical(tenantValue, "tenantId", 64);
        if (tenantValue.contains("*") || "default".equals(tenantValue)) {
            throw new InvalidInboxEventException("Explicit tenantId required");
        }
        var source = event.getSource() == null ? null : event.getSource().toString();
        required(source, "aggregate source", 128);
        required(event.getSubject(), "aggregate ID", 128);
        var versionText = CloudEventUtils.readString(event, CloudEventUtils.EXT_AGGREGATE_VERSION).orElse(null);
        if (versionText == null || !versionText.matches("0|[1-9][0-9]{0,18}")) {
            throw new InvalidInboxEventException("Explicit nonnegative aggregate version is required");
        }
        long version;
        try { version = Long.parseLong(versionText); }
        catch (NumberFormatException invalid) { throw new InvalidInboxEventException("Aggregate version exceeds supported range", invalid); }
        return new Facts(tenantValue, consumer, event.getId(), event.getType(), source, event.getSubject(), version, fingerprint(event));
    }

    private static void requiredCanonical(String value, String name, int maximum) {
        required(value, name, maximum);
        if (!value.equals(value.strip())) {
            throw new InvalidInboxEventException("Inbox " + name + " must have no surrounding whitespace");
        }
    }

    private static void required(String value, String name, int maximum) {
        if (value == null || value.isBlank() || value.codePoints().anyMatch(Character::isISOControl) || value.codePointCount(0, value.length()) > maximum) {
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
