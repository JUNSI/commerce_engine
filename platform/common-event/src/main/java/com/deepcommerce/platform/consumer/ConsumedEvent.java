package com.deepcommerce.platform.consumer;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Data
@Entity
@Table(name = "consumed_events",
    uniqueConstraints = @UniqueConstraint(
        name = "uq_inbox_tenant_consumer_event",
        columnNames = {"tenant_id", "handler_name", "event_id"}
    ),
    indexes = {
        @Index(name = "idx_consumed_event_id", columnList = "eventId"),
        @Index(name = "idx_inbox_tenant_handler", columnList = "tenantId,handlerName"),
        @Index(name = "idx_inbox_aggregate", columnList = "aggregateSource,aggregateId"),
        @Index(name = "idx_inbox_outcome", columnList = "outcome,createdAt")
    }
)
public class ConsumedEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "handler_name", nullable = false, length = 128)
    private String handlerName;

    @Column(name = "event_fingerprint", length = 64)
    private String eventFingerprint;

    @Column(name = "aggregate_source", length = 128)
    private String aggregateSource;

    @Column(name = "aggregate_id", length = 128)
    private String aggregateId;

    @Column(name = "aggregate_version")
    private Long aggregateVersion;

    @Column(name = "processing_token", length = 64)
    private String processingToken;

    @Column(name = "outcome", length = 16)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private InboxOutcome outcome = InboxOutcome.PENDING;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public enum InboxOutcome {
        PENDING, APPLIED, DUPLICATE, STALE, FAILED
    }
}
