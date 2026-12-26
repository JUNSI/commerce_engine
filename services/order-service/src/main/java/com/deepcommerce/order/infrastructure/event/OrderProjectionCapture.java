package com.deepcommerce.order.infrastructure.event;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

/** Record the final local revision after ownership assignment and before the order transaction commits. */
@Component
@ConditionalOnProperty(name = "ce.order-search.capture-enabled", havingValue = "true")
public class OrderProjectionCapture {
    private final EntityManager entities;
    private final JdbcTemplate jdbc;
    private final ObjectProvider<OrderProjectionFacts> providers;
    private final ObjectProvider<OutboxWriter> writers;
    private final ObjectMapper mapper;

    public OrderProjectionCapture(EntityManager entities, JdbcTemplate jdbc, ObjectProvider<OrderProjectionFacts> providers,
            ObjectProvider<OutboxWriter> writers, ObjectMapper mapper) {
        this.entities = entities;
        this.jdbc = jdbc;
        this.providers = providers;
        this.writers = writers;
        this.mapper = mapper;
    }

    public void requestProjection(Order order) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || order == null || order.getId() == null || !entities.contains(order)) {
            throw new IllegalStateException("Projection requires a managed order in its write transaction");
        }
        for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof Capture pending && pending.order == order) return;
        }
        TransactionSynchronizationManager.registerSynchronization(new Capture(order));
    }

    private final class Capture implements TransactionSynchronization {
        private final Order order;
        private Capture(Order order) { this.order = order; }

        @Override
        public void beforeCommit(boolean readOnly) {
            if (readOnly || !entities.contains(order)) throw new IllegalStateException("Order transaction lost");
            entities.flush();
            capture(order);
        }
    }

    private void capture(Order order) {
        var provider = providers.getIfUnique();
        var writer = writers.getIfUnique();
        if (provider == null || writer == null) throw new IllegalStateException("Trusted projection source unavailable");
        String id = order.getId().toString();
        var facts = provider.forProjection(order.getId(), order.getOrderNo());
        if (facts == null || order.getOrderNo() == null || !order.getOrderNo().equals(facts.bizKey())
                || !Objects.equals(order.getVersion(), facts.aggregateVersion())
                || facts.traceId() == null || facts.traceId().isBlank()
                || (facts.channel() != null && !facts.channel().equals(order.getChannel()))) {
            throw new IllegalStateException("Projection requires the pinned creation facts of this order revision");
        }
        var snapshot = jdbc.queryForObject("""
                SELECT o.id, o.version, o.order_no, o.channel, o.status, a.order_no AS assigned_no,
                       a.tenant_id, a.maison_id, a.market_id, a.selling_entity_id
                  FROM orders o JOIN order_ownership a ON a.order_id=o.id
                 WHERE o.id=? FOR UPDATE
                """, (rows, index) -> {
            if (!order.getOrderNo().equals(rows.getString("assigned_no"))
                    || !order.getOrderNo().equals(rows.getString("order_no"))
                    || !order.getVersion().equals(rows.getObject("version", Long.class))
                    || !facts.tenantId().equals(rows.getString("tenant_id"))) {
                throw new IllegalStateException("Order and ownership must agree exactly");
            }
            return new OrderProjectionSnapshot(rows.getLong("id"), rows.getLong("version"),
                    rows.getString("tenant_id"), rows.getString("maison_id"), rows.getString("market_id"),
                    rows.getString("selling_entity_id"), rows.getString("order_no"), rows.getString("channel"),
                    rows.getString("status"), facts.releaseId());
        }, order.getId());
        try {
            String payload = mapper.writeValueAsString(snapshot);
            var existing = jdbc.query("""
                    SELECT event_id, payload, tenant_id, release_id, biz_key, destination FROM outbox_events
                     WHERE tenant_id=? AND aggregate_type='order' AND aggregate_id=? AND aggregate_version=?
                       AND event_type=? FOR UPDATE
                    """, (rs, n) -> rs.getString("event_id") != null && !rs.getString("event_id").isBlank()
                            && payload.equals(rs.getString("payload")) && facts.tenantId().equals(rs.getString("tenant_id"))
                            && facts.releaseId().equals(rs.getString("release_id"))
                            && order.getOrderNo().equals(rs.getString("biz_key"))
                            && OrderProjectionSnapshot.ROUTING_KEY.equals(rs.getString("destination")),
                    facts.tenantId(), id, order.getVersion(), OrderProjectionSnapshot.EVENT_TYPE);
            if (!existing.isEmpty()) {
                if (existing.size() != 1 || !existing.get(0)) throw new IllegalStateException("Conflicting projection origin");
                return;
            }
            var receipt = writer.append(facts, "order", id, OrderProjectionSnapshot.EVENT_TYPE,
                    payload, OrderProjectionSnapshot.ROUTING_KEY);
            if (receipt.getEventId() == null || receipt.getEventId().isBlank()) {
                throw new IllegalStateException("Projection requires a stable Outbox event ID");
            }
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize order projection", failure);
        }
    }
}
