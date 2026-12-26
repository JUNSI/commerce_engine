package com.deepcommerce.apps.commerce.rma;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "commerce_return_requests")
@Data
public class ReturnCase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "return_no", nullable = false, unique = true, length = 64)
    private String returnNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "return_type", nullable = false, length = 24)
    private String returnType;

    @Column(length = 512)
    private String reason;

    @Column(name = "refund_amount", precision = 18, scale = 2)
    private BigDecimal refundAmount;

    @Column(length = 8)
    private String currency;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "pickup_tracking_no", length = 128)
    private String pickupTrackingNo;

    @Column(name = "warehouse_receipt_at")
    private LocalDateTime warehouseReceiptAt;

    @Column(name = "inspection_result", length = 24)
    private String inspectionResult;

    @Column(name = "inspector_note", length = 512)
    private String inspectorNote;

    @Column(name = "refund_no", length = 64)
    private String refundNo;

    @Column(name = "refund_status", length = 32)
    private String refundStatus;

    @Column(name = "refund_failure_reason", length = 512)
    private String refundFailureReason;

    @Column(name = "oms_return_no", length = 128)
    private String omsReturnNo;

    @Column(name = "oms_exchange_no", length = 128)
    private String omsExchangeNo;

    @Column(name = "replacement_order_no", length = 64)
    private String replacementOrderNo;

    @Column(name = "oms_status", length = 64)
    private String omsStatus;

    @Column(name = "carrier_booking_no", length = 128)
    private String carrierBookingNo;

    @Column(name = "restock_status", length = 32)
    private String restockStatus;

    @Column(name = "external_failure_reason", length = 512)
    private String externalFailureReason;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "created_by", length = 128)
    private String createdBy;

    @Version
    private Long version = 0L;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
