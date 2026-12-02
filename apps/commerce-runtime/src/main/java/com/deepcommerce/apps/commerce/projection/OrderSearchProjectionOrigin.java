package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.InboxReconciliationRequiredException;
import com.deepcommerce.platform.consumer.InvalidInboxEventException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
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
class OrderSearchProjectionOrigin {
    record Source(CloudEvent envelope, OrderSearchProjection snapshot, boolean published) {}

    private final OutboxEventRepository outbox;
    private final OrderOwnershipRepository ownership;
    private final ObjectMapper mapper;

    OrderSearchProjectionOrigin(OutboxEventRepository outbox, OrderOwnershipRepository ownership, ObjectMapper mapper) {
        this.outbox = outbox;
        this.ownership = ownership;
        this.mapper = mapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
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
        if (eventId == null) {
            throw invalid();
        }
        var stored = outbox.findByEventId(eventId).orElseThrow(OrderSearchProjectionOrigin::invalid);
        if (!eventId.equals(stored.getEventId())
                || !OrderSearchProjection.EVENT_TYPE.equals(stored.getEventType())
                || !"order".equals(stored.getAggregateType())
                || !OrderSearchProjection.ROUTING_KEY.equals(stored.getDestination())) {
            throw invalid();
        }
        var envelope = CloudEventUtils.fromOutbox(stored);
        verifyEnvelope.accept(envelope);
        try {
            var snapshot = mapper.readValue(stored.getPayload(), OrderSearchProjection.class);
            if (!Long.toString(snapshot.orderId()).equals(stored.getAggregateId())
                    || !snapshot.tenantId().equals(stored.getTenantId())
                    || !Objects.equals(snapshot.version(), stored.getAggregateVersion())) {
                throw invalid();
            }
            var current = ownership.findOwnedOrder(snapshot.orderId(), snapshot.scope())
                    .orElseThrow(() -> new InboxReconciliationRequiredException("Projection origin scope is unavailable"));
            if (current.getVersion() == null || current.getVersion() < snapshot.version()) {
                throw new InboxReconciliationRequiredException("Projection version is ahead of persisted order");
            }
            return new Source(envelope, snapshot, stored.getProcessedAt() != null);
        } catch (IOException failure) {
            throw new InvalidInboxEventException("Invalid stored order search projection", failure);
        }
    }

    private void requireMatchingEnvelope(CloudEvent incoming, CloudEvent expected) {
        if (!Objects.equals(incoming.getSpecVersion(), expected.getSpecVersion())
                || !Objects.equals(incoming.getType(), expected.getType())
                || !Objects.equals(incoming.getSource(), expected.getSource())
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
