package com.deepcommerce.platform.outbox;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Data
@Entity
@Table(name = "outbox_events", indexes = {
    @Index(name = "idx_outbox_event_id", columnList = "eventId"),
    @Index(name = "idx_outbox_tenant", columnList = "tenantId,sourceService"),
    @Index(name = "idx_outbox_lease", columnList = "leaseToken,leaseUntil")
})
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", length = 64, updatable = false)
    private String eventId;

    @Column(name = "tenant_id", length = 64, updatable = false)
    private String tenantId;

    @Column(name = "source_service", length = 128, updatable = false)
    private String sourceService;

    @Column(name = "aggregate_type", nullable = false, length = 64)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 64)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "destination", length = 128)
    private String destination;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    /** CloudEvents extension: event version (e.g. 1.0). */
    @Column(name = "event_version", length = 16)
    private String eventVersion = "1.0";

    /** CloudEvents extension: aggregate version for optimistic concurrency. */
    @Column(name = "aggregate_version")
    private Long aggregateVersion;

    /** Trace ID for distributed tracing correlation. */
    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "release_id", length = 128, updatable = false)
    private String releaseId;

    @Column(name = "correlation_id", length = 128, updatable = false)
    private String correlationId;

    @Column(name = "channel", length = 64, updatable = false)
    private String channel;

    @Column(name = "store_code", length = 64, updatable = false)
    private String storeCode;

    @Column(name = "biz_key", length = 256, updatable = false)
    private String bizKey;

    @Column(name = "lease_token", length = 64)
    private String leaseToken;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    public static OutboxEvent create(OutboxCreationFacts facts, String aggregateType, String aggregateId,
                                      String eventType, String payload, String destination) {
        OutboxEvent event = new OutboxEvent();
        event.setEventId(java.util.UUID.randomUUID().toString());
        event.setTenantId(facts.tenantId());
        event.setSourceService(facts.sourceService());
        event.setAggregateVersion(facts.aggregateVersion());
        event.setTraceId(facts.traceId());
        event.setReleaseId(facts.releaseId());
        event.setCorrelationId(facts.correlationId());
        event.setChannel(facts.channel());
        event.setStoreCode(facts.storeCode());
        event.setBizKey(facts.bizKey());
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(payload);
        event.setDestination(destination);
        return event;
    }
}
