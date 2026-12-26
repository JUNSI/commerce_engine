package com.deepcommerce.payment.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@Entity
@Table(name = "refunds")
@EqualsAndHashCode(callSuper = true)
public class Refund extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "refund_no", nullable = false, unique = true)
    private String refundNo;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "reason")
    private String reason;

    @Column(name = "third_party_refund_id")
    private String thirdPartyRefundId;

    @Column(name = "refunded_at")
    private java.time.LocalDateTime refundedAt;

    @Column(name = "channel")
    private String channel;
}
