package com.deepcommerce.subscription.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "subscriptions")
@EqualsAndHashCode(callSuper = true)
public class Subscription extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subscription_no", nullable = false, unique = true, length = 32)
    private String subscriptionNo;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(name = "plan_code", nullable = false, length = 32)
    private String planCode;

    @Column(name = "plan_name", nullable = false, length = 64)
    private String planName;

    @Column(name = "billing_cycle", nullable = false, length = 16)
    private String billingCycle;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(nullable = false, length = 4)
    private String currency = "CNY";

    @Column(name = "next_billing_at")
    private LocalDateTime nextBillingAt;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "cancel_reason", length = 256)
    private String cancelReason;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Column(name = "max_pauses", nullable = false)
    private Integer maxPauses = 3;

    @Column(name = "pause_count", nullable = false)
    private Integer pauseCount = 0;

    @Column(name = "paused_until")
    private LocalDateTime pausedUntil;

    @Column(name = "auto_renew", nullable = false)
    private Boolean autoRenew = true;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
