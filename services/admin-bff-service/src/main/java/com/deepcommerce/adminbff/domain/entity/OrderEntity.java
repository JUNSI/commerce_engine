package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "orders")
public class OrderEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, length = 64, unique = true)
    private String orderNo;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "total_amount", precision = 18, scale = 2)
    private BigDecimal totalAmount;

    @Column(length = 8)
    private String currency;

    @Column(name = "risk_decision", length = 32)
    private String riskDecision;

    @Column(name = "risk_reason", length = 256)
    private String riskReason;

    @Column(name = "ecom_decision", length = 32)
    private String ecomDecision;

    @Column(name = "ecom_comment", length = 256)
    private String ecomComment;

    @Column(name = "cancel_reason", length = 256)
    private String cancelReason;

    @Column(length = 32)
    private String channel;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Version
    private Integer version;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
