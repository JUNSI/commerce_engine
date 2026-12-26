package com.deepcommerce.apps.commerce.fulfillment;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Durable order fulfillment process (Process Manager / Saga) owned by commerce-runtime.
 * Persists step state, external references, failure reason and retry metadata so a restart
 * or upstream timeout can resume/reconcile without duplicating external writes.
 */
@Data
@Entity
@Table(name = "commerce_fulfillment_processes", uniqueConstraints = {
    @UniqueConstraint(name = "uk_fulfillment_process_no", columnNames = "process_no"),
    @UniqueConstraint(name = "uk_fulfillment_order", columnNames = {"tenant_id", "order_no"})
}, indexes = {
    @Index(name = "idx_fulfillment_status", columnList = "tenant_id,status"),
    @Index(name = "idx_fulfillment_scope", columnList = "tenant_id,maison_id,market_id,selling_entity_id")
})
public class FulfillmentProcess {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "process_no", nullable = false, unique = true, length = 64)
    private String processNo;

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

    @Column(name = "quote_no", length = 64)
    private String quoteNo;

    @Column(length = 32)
    private String channel;

    @Column(name = "store_code", length = 64)
    private String storeCode;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "total_amount", precision = 18, scale = 2)
    private BigDecimal totalAmount;

    @Column(length = 8)
    private String currency;

    @Column(name = "risk_decision", length = 32)
    private String riskDecision;

    @Column(nullable = false, length = 48)
    private String status;

    @Column(name = "current_step", nullable = false, length = 48)
    private String currentStep;

    @Column(name = "reservation_no", length = 64)
    private String reservationNo;

    @Column(name = "payment_intent_no", length = 64)
    private String paymentIntentNo;

    @Column(name = "payment_no", length = 64)
    private String paymentNo;

    @Column(name = "oms_order_no", length = 128)
    private String omsOrderNo;

    @Column(name = "preorder_no", length = 128)
    private String preorderNo;

    @Column(name = "preorder_status", length = 32)
    private String preorderStatus;

    @Column(name = "preorder_expires_at")
    private LocalDateTime preorderExpiresAt;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount = 0;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "carrier_booking_no", length = 128)
    private String carrierBookingNo;

    @Column(name = "carrier_label_no", length = 128)
    private String carrierLabelNo;

    @Column(name = "carrier_tracking_no", length = 128)
    private String carrierTrackingNo;

    @Column(name = "carrier_status", length = 32)
    private String carrierStatus;

    @Column(name = "carrier_error", length = 512)
    private String carrierError;

    @Column(name = "shipping_address_json", columnDefinition = "TEXT")
    private String shippingAddressJson;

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
