package com.deepcommerce.apps.commerce.fulfillment;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Immutable callback processing fact for order status convergence (OMS etc.).
 * Stores raw/mapped status even when unknown so nothing is silently dropped.
 */
@Data
@Entity
@Table(name = "commerce_order_callback_events", uniqueConstraints = {
    @UniqueConstraint(name = "uk_order_callback_event", columnNames = {"tenant_id", "provider", "event_id"})
}, indexes = {
    @Index(name = "idx_order_callback_order", columnList = "tenant_id,order_no")
})
public class OrderCallbackEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "external_order_no", length = 128)
    private String externalOrderNo;

    @Column(name = "external_status", length = 64)
    private String externalStatus;

    @Column(name = "mapped_status", length = 64)
    private String mappedStatus;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(nullable = false)
    private Boolean replayed = false;

    @Column(name = "trace_id", length = 128)
    private String traceId;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @PrePersist
    void prePersist() {
        if (receivedAt == null) receivedAt = LocalDateTime.now();
    }
}
