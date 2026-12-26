package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "payment_attempts")
@Data
public class PaymentAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_no", nullable = false, unique = true, length = 64)
    private String attemptNo;

    @Column(name = "intent_no", nullable = false, length = 64)
    private String intentNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "provider_reference", length = 128)
    private String providerReference;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    private Boolean simulated = true;

    @Column(name = "simulate_result", length = 32)
    private String simulateResult;

    @Column(name = "query_result", length = 32)
    private String queryResult;

    @Column(name = "response_code", length = 64)
    private String responseCode;

    @Column(name = "response_message", length = 512)
    private String responseMessage;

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
