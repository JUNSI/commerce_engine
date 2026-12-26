package com.deepcommerce.apps.commerce.trace;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "transaction_trace_events")
@Data
public class TraceEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_key", nullable = false, length = 64)
    private String eventKey;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "reference_id", nullable = false, length = 128)
    private String referenceId;

    @Column(nullable = false, length = 64)
    private String source;

    @Column(nullable = false, length = 64)
    private String stage;

    @Column(name = "stage_key", nullable = false, length = 64)
    private String stageKey;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 512)
    private String message;

    @Column(name = "details_json", columnDefinition = "TEXT")
    private String detailsJson;

    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (occurredAt == null) occurredAt = LocalDateTime.now();
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
