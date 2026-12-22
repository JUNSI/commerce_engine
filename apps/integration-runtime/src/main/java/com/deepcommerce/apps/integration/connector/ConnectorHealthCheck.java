package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Persisted connector health probe result. Only LIVE probes may confirm health; simulated
 * connectors never write a false healthy check here.
 */
@Entity
@Table(name = "connector_health_checks", indexes = {
    @Index(name = "idx_health_instance", columnList = "connector_id,instance_id,checked_at"),
    @Index(name = "idx_health_checked", columnList = "checked_at")
})
@Data
public class ConnectorHealthCheck {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(name = "instance_id", length = 96)
    private String instanceId;

    @Column(length = 32)
    private String environment;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(nullable = false, length = 32)
    private String source;

    @Column(length = 256)
    private String reason;

    @Column(length = 512)
    private String detail;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "checked_at", nullable = false)
    private LocalDateTime checkedAt = LocalDateTime.now();

    @PrePersist
    void prePersist() {
        if (checkedAt == null) checkedAt = LocalDateTime.now();
    }
}
