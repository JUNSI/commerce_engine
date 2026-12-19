package com.deepcommerce.adapterframework.callback;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Tenant-scoped idempotency record for accepted integration callbacks.
 * Backed by a unique key on (tenant_id, vendor, biz_key, payload_hash).
 */
@Entity
@Table(name = "integration_callbacks", uniqueConstraints = {
        @UniqueConstraint(name = "uk_integration_callback",
                columnNames = {"tenant_id", "vendor", "biz_key", "payload_hash"})
}, indexes = {
        @Index(name = "idx_integration_callback_received", columnList = "received_at")
})
@Data
public class IntegrationCallback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 64)
    private String vendor;

    @Column(name = "biz_key", nullable = false, length = 256)
    private String bizKey;

    @Column(name = "event_type", nullable = false, length = 128)
    private String eventType;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(nullable = false, length = 32)
    private String outcome;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;
}
