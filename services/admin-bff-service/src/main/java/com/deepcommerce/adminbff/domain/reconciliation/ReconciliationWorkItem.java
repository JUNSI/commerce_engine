package com.deepcommerce.adminbff.domain.reconciliation;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "reconciliation_work_items", uniqueConstraints = {
    @UniqueConstraint(name = "uk_reconciliation_work_item_no", columnNames = "work_item_no")
}, indexes = {
    @Index(name = "idx_reconciliation_scope", columnList = "tenant_id,maison_id,domain,status")
})
public class ReconciliationWorkItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "work_item_no", nullable = false, unique = true, length = 64)
    private String workItemNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(nullable = false, length = 64)
    private String domain;

    @Column(name = "task_key", length = 128)
    private String taskKey;

    @Column(name = "external_ref", length = 128)
    private String externalRef;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "discrepancy_type", nullable = false, length = 64)
    private String discrepancyType;

    @Column(length = 24)
    private String severity;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 128)
    private String assignee;

    @Column(length = 512)
    private String reason;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "last_action", length = 64)
    private String lastAction;

    @Column(name = "last_action_by", length = 128)
    private String lastActionBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() { updatedAt = LocalDateTime.now(); }
}
