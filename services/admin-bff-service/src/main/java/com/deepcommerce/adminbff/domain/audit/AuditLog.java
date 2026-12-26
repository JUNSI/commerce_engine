package com.deepcommerce.adminbff.domain.audit;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "admin_audit_logs", indexes = {
    @Index(name = "idx_audit_entity", columnList = "entity_type,entity_id"),
    @Index(name = "idx_audit_operator", columnList = "operator"),
    @Index(name = "idx_audit_created", columnList = "created_at")
})
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "entity_type", nullable = false, length = 64)
    private String entityType;

    @Column(name = "entity_id", nullable = false, length = 128)
    private String entityId;

    @Column(name = "action", nullable = false, length = 64)
    private String action;

    @Column(name = "operator", length = 128)
    private String operator;

    @Column(name = "operator_id", length = 64)
    private String operatorId;

    @Column(name = "before_snapshot", length = 4000)
    private String beforeSnapshot;

    @Column(name = "after_snapshot", length = 4000)
    private String afterSnapshot;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(name = "request_path", length = 512)
    private String requestPath;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "result", length = 32)
    private String result;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "workspace_id", length = 64)
    private String workspaceId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "recorded_at")
    private LocalDateTime recordedAt;

    @Column(name = "sequence_no")
    private Long sequenceNo;

    @Column(name = "prev_hash", length = 64)
    private String prevHash;

    @Column(name = "entry_hash", length = 64)
    private String entryHash;
}
