package com.deepcommerce.apps.management.ciam;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "customer_sessions", uniqueConstraints = {
    @UniqueConstraint(name = "uk_customer_session", columnNames = "session_id")
}, indexes = {
    @Index(name = "idx_customer_session_customer", columnList = "tenant_id,customer_id,status")
})
public class CustomerSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false, unique = true, length = 64)
    private String sessionId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "customer_id", nullable = false, length = 128)
    private String customerId;

    @Column(length = 32)
    private String channel;

    @Column(name = "device_id", length = 128)
    private String deviceId;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoked_reason", length = 256)
    private String revokedReason;

    @PrePersist
    void prePersist() { if (issuedAt == null) issuedAt = LocalDateTime.now(); }
}
