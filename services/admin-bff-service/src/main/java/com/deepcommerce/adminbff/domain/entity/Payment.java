package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "payments")
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_no", nullable = false, length = 64, unique = true)
    private String paymentNo;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(length = 8)
    private String currency;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "payment_method", length = 32)
    private String paymentMethod;

    @Column(name = "third_party_tx_id", length = 128)
    private String thirdPartyTxId;

    @Column(name = "external_payment_id")
    private Long externalPaymentId;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
