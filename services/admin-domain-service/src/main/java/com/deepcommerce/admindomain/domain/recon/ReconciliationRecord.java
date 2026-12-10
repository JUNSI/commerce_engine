package com.deepcommerce.admindomain.domain.recon;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "reconciliation_records")
public class ReconciliationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reconciliation_no", nullable = false, length = 32, unique = true)
    private String reconciliationNo;

    @Column(length = 16)
    private String channel;

    @Column(name = "adapter_vendor", length = 64)
    private String adapterVendor;

    @Column(name = "order_no", length = 32)
    private String orderNo;

    @Column(name = "payment_no", length = 32)
    private String paymentNo;

    @Column(name = "platform_amount", precision = 16, scale = 2)
    private BigDecimal platformAmount;

    @Column(name = "channel_amount", precision = 16, scale = 2)
    private BigDecimal channelAmount;

    @Column(name = "diff_amount", precision = 16, scale = 2)
    private BigDecimal diffAmount;

    @Column(length = 16)
    private String status;

    @Column(name = "confirmed_by", length = 64)
    private String confirmedBy;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "adjusted_by", length = 64)
    private String adjustedBy;

    @Column(name = "adjusted_at")
    private LocalDateTime adjustedAt;

    @Column(name = "closed_by", length = 64)
    private String closedBy;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(length = 512)
    private String remark;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
