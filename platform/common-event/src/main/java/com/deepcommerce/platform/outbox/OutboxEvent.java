package com.deepcommerce.platform.outbox;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Data
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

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
}
