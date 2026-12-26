package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Durable dedupe/processing receipt for inbound external callbacks (OMS etc.).
 * Unique per tenant + provider + eventId; failed forward attempts remain retryable.
 */
@Data
@Entity
@Table(name = "integration_callback_receipts", uniqueConstraints = {
    @UniqueConstraint(name = "uk_integration_callback_event", columnNames = {"tenant_id", "provider", "event_id"})
}, indexes = {
    @Index(name = "idx_integration_callback_order", columnList = "tenant_id,order_no"),
    @Index(name = "idx_integration_callback_status", columnList = "status")
})
public class IntegrationCallbackReceipt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "external_status", length = 64)
    private String externalStatus;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(name = "signature_valid", nullable = false)
    private Boolean signatureValid = true;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (receivedAt == null) receivedAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
