package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.InboxReconciliationRequiredException;
import com.deepcommerce.platform.consumer.InvalidInboxEventException;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.Objects;
import java.util.function.Consumer;

/** Loads the committed order, scope and immutable broker envelope from the Commerce database. */
@Service
@Profile("commerce-worker")
@ConditionalOnProperty(name="ce.order-search.enabled", havingValue="true")
class OrderSearchProjectionOrigin {
    record Source(CloudEvent envelope, OrderProjectionSnapshot snapshot, boolean published) {}

    private final EntityManager outbox;
    private final JdbcTemplate ownership;
    private final ObjectMapper mapper;

    OrderSearchProjectionOrigin(EntityManager outbox, JdbcTemplate ownership, ObjectMapper mapper) {
        this.outbox = outbox;
        this.ownership = ownership;
        this.mapper = mapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    }

    @Transactional(readOnly = true)
    public Source load(String eventId) {
        return load(eventId, ignored -> {});
    }

    @Transactional(readOnly = true)
    public Source load(CloudEvent incoming) {
        if (incoming == null) {
            throw invalid();
        }
        return load(incoming.getId(), expected -> requireMatchingEnvelope(incoming, expected));
    }

    private Source load(String eventId, Consumer<CloudEvent> verifyEnvelope) {
        if (eventId == null || eventId.isBlank() || eventId.length() > 64) {
            throw invalid();
        }
        var rows = outbox.createQuery("select e from OutboxEvent e where e.eventId = :id", OutboxEvent.class)
                .setParameter("id", eventId).setMaxResults(2).getResultList();
        if (rows.size() != 1) throw invalid();
        var stored = rows.get(0);
        if (!eventId.equals(stored.getEventId())
                || !OrderProjectionSnapshot.EVENT_TYPE.equals(stored.getEventType())
                || !"order".equals(stored.getAggregateType()) || stored.getAggregateVersion() == null
                || stored.getPayload() == null || stored.getCreatedAt() == null || stored.getTenantId() == null
                || stored.getSourceService() == null || stored.getSourceService().isBlank()
                || stored.getTraceId() == null || stored.getTraceId().isBlank() || stored.getReleaseId() == null
                || !"1.0".equals(stored.getEventVersion())
                || !OrderProjectionSnapshot.ROUTING_KEY.equals(stored.getDestination())) {
            throw invalid();
        }
        var envelope = CloudEventUtils.fromOutbox(stored);
        verifyEnvelope.accept(envelope);
        try {
            var snapshot = mapper.readValue(stored.getPayload(), OrderProjectionSnapshot.class);
            if (snapshot == null || !snapshot.releaseId().equals(stored.getReleaseId())
                    || (stored.getChannel() != null && !snapshot.channel().equals(stored.getChannel()))
                    || !Long.toString(snapshot.orderId()).equals(stored.getAggregateId())
                    || !snapshot.orderNo().equals(stored.getBizKey())
                    || !snapshot.tenantId().equals(stored.getTenantId())
                    || !Objects.equals(snapshot.version(), stored.getAggregateVersion())) {
                throw invalid();
            }
            var matches = ownership.query("""
                    SELECT o.order_no, o.version, o.is_deleted, o.status, o.channel, a.order_no AS assigned_no,
                           a.tenant_id, a.maison_id, a.market_id, a.selling_entity_id
                      FROM orders o JOIN order_ownership a ON a.order_id=o.id WHERE o.id=?
                    """, (rs, index) -> {
                var version = rs.getObject("version", Long.class);
                return Boolean.FALSE.equals(rs.getObject("is_deleted", Boolean.class))
                        && version != null && version >= snapshot.version()
                        && snapshot.orderNo().equals(rs.getString("order_no"))
                        && snapshot.orderNo().equals(rs.getString("assigned_no"))
                        && snapshot.tenantId().equals(rs.getString("tenant_id"))
                        && snapshot.maisonId().equals(rs.getString("maison_id"))
                        && snapshot.marketId().equals(rs.getString("market_id"))
                        && snapshot.sellingLegalEntityId().equals(rs.getString("selling_entity_id"))
                        && (version > snapshot.version() || (snapshot.status().equals(rs.getString("status"))
                        && snapshot.channel().equals(rs.getString("channel"))));
            }, snapshot.orderId());
            if (matches.size() != 1 || !matches.get(0)) {
                throw new InboxReconciliationRequiredException("Order projection scope or version differs from its origin");
            }
            return new Source(envelope, snapshot, stored.getProcessedAt() != null);
        } catch (IOException failure) {
            throw new InvalidInboxEventException("Invalid stored order search projection", failure);
        }
    }

    private void requireMatchingEnvelope(CloudEvent incoming, CloudEvent expected) {
        if (!Objects.equals(incoming.getSpecVersion(), expected.getSpecVersion())
                || !Objects.equals(incoming.getType(), expected.getType())
                || !expected.getSource().toString().equals(String.valueOf(incoming.getSource()))
                || !Objects.equals(incoming.getSubject(), expected.getSubject())
                || !Objects.equals(incoming.getDataContentType(), expected.getDataContentType())
                || !Objects.equals(incoming.getDataSchema(), expected.getDataSchema())
                || incoming.getTime() == null || !incoming.getTime().toInstant().equals(expected.getTime().toInstant())
                || !incoming.getExtensionNames().equals(expected.getExtensionNames()) || incoming.getData() == null) throw invalid();
        for (String name : expected.getExtensionNames()) {
            if (!Objects.equals(incoming.getExtension(name), expected.getExtension(name))) throw invalid();
        }
        try {
            // The structured transport may normalize JSON whitespace/numeric scale. Return the authoritative stored snapshot.
            if (!mapper.readTree(expected.getData().toBytes()).equals(mapper.readTree(incoming.getData().toBytes()))) throw invalid();
        } catch (IOException failure) {
            throw new InvalidInboxEventException("Invalid order search projection payload", failure);
        }
    }

    private static InvalidInboxEventException invalid() {
        return new InvalidInboxEventException("Order search envelope does not match its durable local origin");
    }
}
