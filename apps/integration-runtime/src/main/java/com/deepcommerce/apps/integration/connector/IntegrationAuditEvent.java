package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "integration_audit_events", indexes = {
    @Index(name = "idx_integration_audit_created", columnList = "created_at"),
    @Index(name = "idx_integration_audit_tenant", columnList = "tenant_id,workspace_id,created_at")
})
@Data
public class IntegrationAuditEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "workspace_id", length = 64)
    private String workspaceId;

    @Column(length = 128)
    private String operator;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(name = "entity_type", nullable = false, length = 64)
    private String entityType;

    @Column(name = "entity_id", nullable = false, length = 128)
    private String entityId;

    @Column(nullable = false, length = 32)
    private String result;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "before_snapshot", length = 4000)
    private String beforeSnapshot;

    @Column(name = "after_snapshot", length = 4000)
    private String afterSnapshot;

    @Column(name = "request_path", length = 512)
    private String requestPath;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
