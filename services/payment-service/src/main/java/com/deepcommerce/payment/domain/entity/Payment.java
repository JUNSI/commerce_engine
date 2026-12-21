package com.deepcommerce.payment.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "payments")
@EqualsAndHashCode(callSuper = true)
public class Payment extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "payment_no", nullable = false, unique = true)
    private String paymentNo;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "order_no")
    private String orderNo;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "payment_method")
    private String paymentMethod;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "expired_at")
    private LocalDateTime expiredAt;

    @Column(name = "expiry_date")
    private LocalDateTime expiryDate;

    @Column(name = "third_party_tx_id")
    private String thirdPartyTxId;

    @Column(name = "third_party_trade_no")
    private String thirdPartyTradeNo;

    @Column(name = "channel")
    private String channel;

    @Column(name = "pbl_token")
    private String pblToken;

    @Column(name = "pbl_url")
    private String pblUrl;

    @Column(name = "installment_plan")
    private String installmentPlan;

    @Column(name = "installment_periods")
    private Integer installmentPeriods;

    @Column(name = "capture_type", length = 16)
    private String captureType;

    @Column(name = "idempotency_key", length = 64, unique = true)
    private String idempotencyKey;

    @Column(name = "antifraud_score")
    private Integer antifraudScore;

    @Column(name = "antifraud_decision", length = 16)
    private String antifraudDecision;

    @Column(name = "metadata", length = 4000)
    private String metadata;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "is_split")
    private Boolean isSplit = false;
}
