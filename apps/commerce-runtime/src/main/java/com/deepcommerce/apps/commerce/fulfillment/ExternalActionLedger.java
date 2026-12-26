package com.deepcommerce.apps.commerce.fulfillment;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Idempotency/audit ledger for outbound side effects (OMS/inventory/payment/carrier).
 * One row per tenant + action type + idempotency key; retries reuse external references.
 */
@Data
@Entity
@Table(name = "commerce_external_action_ledger", uniqueConstraints = {
    @UniqueConstraint(name = "uk_ext_action_idem", columnNames = {"tenant_id", "action_type", "idempotency_key"})
}, indexes = {
    @Index(name = "idx_ext_action_order", columnList = "tenant_id,order_no"),
    @Index(name = "idx_ext_action_process", columnList = "tenant_id,process_no")
})
public class ExternalActionLedger {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "process_no", length = 64)
    private String processNo;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "action_type", nullable = false, length = 64)
    private String actionType;

    @Column(name = "idempotency_key", nullable = false, length = 160)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "external_reference", length = 128)
    private String externalReference;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "last_response_json", columnDefinition = "TEXT")
    private String lastResponseJson;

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
