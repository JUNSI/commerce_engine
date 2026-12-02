package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import com.deepcommerce.platform.consumer.InvalidInboxEventException;
import com.deepcommerce.platform.consumer.InboxReconciliationRequiredException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.cloudevents.CloudEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Worker-side local-origin validation only; it neither writes search nor acknowledges broker deliveries. */
@Service
@Profile("commerce-worker")
public class OrderSearchProjectionReader {
    private final OutboxEventRepository outbox;
    private final OrderOwnershipRepository ownership;
    private final ObjectMapper mapper;

    public OrderSearchProjectionReader(OutboxEventRepository outbox, OrderOwnershipRepository ownership, ObjectMapper mapper) {
        this.outbox = outbox;
        this.ownership = ownership;
        this.mapper = mapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    @Transactional(readOnly = true)
    public OrderSearchProjection read(CloudEvent incoming) {
        if (incoming == null || incoming.getId() == null) throw invalid();
        var stored = outbox.findByEventId(incoming.getId()).orElseThrow(OrderSearchProjectionReader::invalid);
        if (!incoming.getId().equals(stored.getEventId())
                || !OrderSearchProjection.EVENT_TYPE.equals(stored.getEventType()) || !"order".equals(stored.getAggregateType())
                || !OrderSearchProjection.ROUTING_KEY.equals(stored.getDestination())) throw invalid();
        var expected = CloudEventUtils.fromOutbox(stored);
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
            if (!mapper.readTree(stored.getPayload()).equals(mapper.readTree(incoming.getData().toBytes()))) throw invalid();
            var snapshot = mapper.readValue(stored.getPayload().getBytes(StandardCharsets.UTF_8), OrderSearchProjection.class);
            if (!Long.toString(snapshot.orderId()).equals(stored.getAggregateId())
                    || !snapshot.tenantId().equals(stored.getTenantId())
                    || !Objects.equals(snapshot.version(), stored.getAggregateVersion())) throw invalid();
            var current = ownership.findOwnedOrder(snapshot.orderId(), snapshot.scope())
                    .orElseThrow(() -> new InboxReconciliationRequiredException("Projection origin scope is unavailable"));
            if (current.getVersion() == null || current.getVersion() < snapshot.version()) {
                throw new InboxReconciliationRequiredException("Projection version is ahead of persisted order");
            }
            return snapshot;
        } catch (java.io.IOException invalidSnapshot) {
            throw new InvalidInboxEventException("Invalid stored Order search projection", invalidSnapshot);
        }
    }

    /** Reconstruct only an already committed local origin, never a new provider/default envelope. */
    @Transactional(readOnly = true)
    public OrderSearchProjection readStored(String eventId) {
        if (eventId == null) throw invalid();
        var stored = outbox.findByEventId(eventId).orElseThrow(OrderSearchProjectionReader::invalid);
        if (!eventId.equals(stored.getEventId())) throw invalid();
        return read(CloudEventUtils.fromOutbox(stored));
    }

    private static InvalidInboxEventException invalid() {
        return new InvalidInboxEventException("Order search envelope does not match its durable local origin");
    }
}
