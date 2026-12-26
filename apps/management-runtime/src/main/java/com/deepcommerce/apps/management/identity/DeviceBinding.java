package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "device_bindings", uniqueConstraints = {
    @UniqueConstraint(name = "uk_device_binding", columnNames = "device_id")
})
public class DeviceBinding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, unique = true, length = 128)
    private String deviceId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "store_code", nullable = false, length = 64)
    private String storeCode;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(name = "certificate_fingerprint", nullable = false, length = 256)
    private String certificateFingerprint;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "bound_at")
    private LocalDateTime boundAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @PrePersist
    void prePersist() { if (boundAt == null) boundAt = LocalDateTime.now(); }
}
