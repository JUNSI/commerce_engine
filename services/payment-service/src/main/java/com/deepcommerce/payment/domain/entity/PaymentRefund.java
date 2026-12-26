package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Payment Runtime owned refund execution record. A refund is always derived from a
 * succeeded payment intent (and optionally a Commerce Runtime RMA) and carries PSP
 * provider status; it is never inferred from local admin state.
 */
@Data
@Entity
@Table(name = "payment_refunds")
public class PaymentRefund {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refund_no", nullable = false, unique = true, length = 64)
    private String refundNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "intent_no", nullable = false, length = 64)
    private String intentNo;

    @Column(name = "payment_no", nullable = false, length = 64)
    private String paymentNo;

    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "rma_no", length = 64)
    private String rmaNo;

    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 512)
    private String reason;

    @Column(length = 32)
    private String channel;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Column(length = 64)
    private String provider;

    @Column(name = "provider_reference", length = 128)
    private String providerReference;

    private Boolean simulated = true;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "allowed_actions", length = 256)
    private String allowedActions;

    @Version
    private Long version = 0L;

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
