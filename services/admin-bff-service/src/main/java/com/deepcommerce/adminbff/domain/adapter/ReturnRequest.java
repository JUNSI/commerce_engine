package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "return_requests")
public class ReturnRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "return_no", nullable = false, unique = true, length = 32)
    private String returnNo;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "return_type", length = 24)
    private String returnType;

    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    @Column(length = 256)
    private String reason;

    @Column(name = "pickup_tracking_no", length = 64)
    private String pickupTrackingNo;

    @Column(name = "warehouse_receipt_at")
    private LocalDateTime warehouseReceiptAt;

    @Column(name = "inspection_result", length = 24)
    private String inspectionResult;

    @Column(name = "refund_amount", precision = 12, scale = 2)
    private BigDecimal refundAmount;

    @Column(name = "refund_status", length = 24)
    private String refundStatus;

    @Transient
    private String refundNo;

    @Transient
    private String refundFailureReason;

    @Transient
    private String currency;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}