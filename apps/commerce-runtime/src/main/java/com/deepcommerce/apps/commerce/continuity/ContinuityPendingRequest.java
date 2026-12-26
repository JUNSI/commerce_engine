package com.deepcommerce.apps.commerce.continuity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "continuity_pending_requests")
@Data
public class ContinuityPendingRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, unique = true, length = 64)
    private String requestNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "quote_no", length = 64)
    private String quoteNo;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "failure_type", nullable = false, length = 32)
    private String failureType;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "decision_json", columnDefinition = "LONGTEXT")
    private String decisionJson;

    @Column(name = "input_json", columnDefinition = "LONGTEXT")
    private String inputJson;

    @Column(name = "allowed_actions", length = 512)
    private String allowedActions;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
