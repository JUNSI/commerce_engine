package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "reconciliation_records")
@Data
public class ReconciliationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String reconciliationNo;
    private String channel;
    private String orderNo;
    private String paymentNo;
    private BigDecimal platformAmount;
    private BigDecimal channelAmount;
    private BigDecimal diffAmount;
    private String status;

    @CreationTimestamp
    private LocalDateTime createdAt;
}
