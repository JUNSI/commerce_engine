package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Tenant/Maison scoped operation record for integration actions. Replaces the legacy global
 * connectors.last_operation_* fields for API exposure so one Maison can never observe another
 * Maison's recent activity.
 */
@Entity
@Table(name = "connector_operation_events", indexes = {
    @Index(name = "idx_operation_scope", columnList = "tenant_id,maison_id,operated_at"),
    @Index(name = "idx_operation_connector", columnList = "tenant_id,maison_id,connector_id,operated_at")
})
@Data
public class ConnectorOperationEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(name = "connector_type", length = 32)
    private String connectorType;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "availability_status", length = 32)
    private String availabilityStatus;

    @Column(nullable = false)
    private Boolean success = true;

    @Column(length = 512)
    private String message;

    @Column(name = "related_connector_id", length = 64)
    private String relatedConnectorId;

    @Column(length = 128)
    private String actor;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "operated_at", nullable = false)
    private LocalDateTime operatedAt = LocalDateTime.now();

    @PrePersist
    void prePersist() {
        if (operatedAt == null) operatedAt = LocalDateTime.now();
    }
}
