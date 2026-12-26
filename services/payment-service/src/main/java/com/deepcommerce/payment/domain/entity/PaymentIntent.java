package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payment_intents")
@Data
public class PaymentIntent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "intent_no", nullable = false, unique = true, length = 64)
    private String intentNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "quote_no", length = 64)
    private String quoteNo;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(name = "merchant_id", nullable = false, length = 64)
    private String merchantId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(length = 32)
    private String channel;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "payment_no", length = 64)
    private String paymentNo;

    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "policy_release_id", length = 64)
    private String policyReleaseId;

    @Column(name = "policy_version", length = 128)
    private String policyVersion;

    @Column(name = "policy_expires_at")
    private LocalDateTime policyExpiresAt;

    @Column(name = "policy_verified_at")
    private LocalDateTime policyVerifiedAt;

    @Column(name = "policy_source", length = 32)
    private String policySource;

    @Column(name = "cart_no", length = 64)
    private String cartNo;

    @Column(name = "checkout_cart_no", length = 64)
    private String checkoutCartNo;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "allowed_actions", length = 512)
    private String allowedActions;

    @Column(name = "last_failure_type", length = 32)
    private String lastFailureType;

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
