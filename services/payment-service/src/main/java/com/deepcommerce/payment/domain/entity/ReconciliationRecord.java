package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "reconciliation_records")
@Data
public class ReconciliationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    private String reconciliationNo;
    private String channel;

    @Column(name = "adapter_vendor", length = 64)
    private String adapterVendor;

    private String orderNo;
    private String paymentNo;

    @Column(name = "refund_no", length = 64)
    private String refundNo;

    @Column(length = 8)
    private String currency;

    @Column(name = "statement_ref", length = 128)
    private String statementRef;

    @Column(name = "match_type", length = 16)
    private String matchType;

    private BigDecimal platformAmount;
    private BigDecimal channelAmount;
    private BigDecimal diffAmount;
    private String status;

    @Column(length = 512)
    private String remark;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}
