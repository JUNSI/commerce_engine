package com.deepcommerce.apps.integration.connector.lifecycle;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "integration_carrier_tracking_events", uniqueConstraints = {
    @UniqueConstraint(name = "uk_carrier_event", columnNames = {"tenant_id", "provider", "event_id"})
}, indexes = {
    @Index(name = "idx_carrier_tracking", columnList = "tenant_id,tracking_no,received_at")
})
public class CarrierTrackingEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @Column(name = "tracking_no", nullable = false, length = 128)
    private String trackingNo;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(name = "return_no", length = 64)
    private String returnNo;

    @Column(nullable = false, length = 64)
    private String status;

    @Column(nullable = false)
    private Boolean anomaly = false;

    @Column(name = "anomaly_reason", length = 512)
    private String anomalyReason;

    @Column(name = "payload_hash", length = 64)
    private String payloadHash;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;

    @PrePersist
    void prePersist() {
        if (receivedAt == null) receivedAt = LocalDateTime.now();
        if (anomaly == null) anomaly = false;
    }
}
