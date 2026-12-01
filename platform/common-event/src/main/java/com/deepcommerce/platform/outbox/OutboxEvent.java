package com.deepcommerce.platform.outbox;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.AccessLevel;
import java.time.Instant;
import java.util.UUID;

/** Immutable publish snapshot. Legacy rows lacking creation facts remain quarantined, never guessed. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false)
    private Long id;

    @Column(name = "event_id", updatable = false, length = 64)
    private String eventId;

    @Column(name = "tenant_id", updatable = false, length = 64)
    private String tenantId;

    @Column(name = "source_service", updatable = false, length = 128)
    private String sourceService;

    @Column(name = "aggregate_type", updatable = false, length = 64)
    private String aggregateType;

    @Column(name = "aggregate_id", updatable = false, length = 64)
    private String aggregateId;

    @Column(name = "event_type", updatable = false, length = 128)
    private String eventType;

    @Column(name = "payload", updatable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "destination", updatable = false, length = 128)
    private String destination;

    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @Column(name = "event_version", updatable = false, length = 16)
    private String eventVersion;

    @Column(name = "aggregate_version", updatable = false)
    private Long aggregateVersion;

    @Column(name = "trace_id", updatable = false, length = 64)
    private String traceId;

    @Column(name = "release_id", updatable = false, length = 128)
    private String releaseId;

    @Column(name = "correlation_id", updatable = false, length = 128)
    private String correlationId;

    @Column(name = "channel", updatable = false, length = 64)
    private String channel;

    @Column(name = "store_code", updatable = false, length = 64)
    private String storeCode;

    @Column(name = "biz_key", updatable = false, length = 256)
    private String bizKey;

    @Column(name = "processed_at")
    private Instant processedAt;
    @Column(name = "lease_token", length = 64)
    private String leaseToken;
    @Column(name = "lease_until")
    private Instant leaseUntil;

    public static OutboxEvent create(OutboxCreationFacts facts, String aggregateType, String aggregateId,
                                     String eventType, String payload, String destination) {
        java.util.Objects.requireNonNull(facts, "Explicit creation facts are required");
        OutboxCreationFacts.required(aggregateType, "aggregateType", 64);
        OutboxCreationFacts.required(aggregateId, "aggregateId", 64);
        OutboxCreationFacts.required(eventType, "eventType", 128);
        java.util.Objects.requireNonNull(payload, "payload");
        if (destination != null) OutboxCreationFacts.required(destination, "destination", 128);
        if (payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                > com.deepcommerce.platform.cloudevents.CloudEventUtils.MAX_INLINE_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Payload exceeds inline outbox limit");
        }
        var event = new OutboxEvent();
        event.eventId = UUID.randomUUID().toString();
        event.createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        event.tenantId = facts.tenantId();
        event.sourceService = facts.sourceService();
        event.aggregateVersion = facts.aggregateVersion();
        event.traceId = facts.traceId();
        event.releaseId = facts.releaseId();
        event.correlationId = facts.correlationId();
        event.channel = facts.channel();
        event.storeCode = facts.storeCode();
        event.bizKey = facts.bizKey();
        event.aggregateType = aggregateType;
        event.aggregateId = aggregateId;
        event.eventType = eventType;
        event.payload = payload;
        event.destination = destination;
        event.eventVersion = "1.0";
        return event;
    }

    @PrePersist
    void requireCompleteSnapshot() {
        OutboxCreationFacts.required(eventId, "eventId", 64);
        new OutboxCreationFacts(tenantId, sourceService, aggregateVersion, traceId, releaseId,
                correlationId, channel, storeCode, bizKey);
    }
}
