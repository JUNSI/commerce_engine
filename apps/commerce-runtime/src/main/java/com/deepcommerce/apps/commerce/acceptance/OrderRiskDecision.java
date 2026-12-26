package com.deepcommerce.apps.commerce.acceptance;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Persisted risk assessment fact for an order acceptance attempt.
 * REVIEW / RPC_ERROR / REJECT are never treated as PASS.
 */
@Entity
@Table(name = "order_risk_decisions", indexes = {
    @Index(name = "idx_order_risk_order", columnList = "tenant_id,order_no,created_at"),
    @Index(name = "idx_order_risk_quote", columnList = "tenant_id,quote_no")
})
@Data
public class OrderRiskDecision {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "quote_no", length = 64)
    private String quoteNo;

    @Column(nullable = false, length = 32)
    private String decision;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(length = 512)
    private String reason;

    @Column(nullable = false)
    private Boolean simulated = false;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
