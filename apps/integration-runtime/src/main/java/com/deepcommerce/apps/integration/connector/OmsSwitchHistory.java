package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable audit/history record for an OMS binding switch. Written in the same
 * transaction as the binding mutation so history and binding cannot diverge.
 */
@Entity
@Table(name = "oms_switch_history", indexes = {
    @Index(name = "idx_oms_switch_scope", columnList = "tenant_id,maison_id,operated_at")
})
@Data
public class OmsSwitchHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "from_connector_id", length = 64)
    private String fromConnectorId;

    @Column(name = "to_connector_id", nullable = false, length = 64)
    private String toConnectorId;

    @Column(nullable = false, length = 512)
    private String reason;

    @Column(name = "operated_by", length = 128)
    private String operatedBy;

    @Column(name = "operated_at", nullable = false)
    private LocalDateTime operatedAt;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(nullable = false)
    private Boolean idempotent = false;

    @PrePersist
    void prePersist() {
        if (operatedAt == null) operatedAt = LocalDateTime.now();
        if (idempotent == null) idempotent = false;
    }
}
