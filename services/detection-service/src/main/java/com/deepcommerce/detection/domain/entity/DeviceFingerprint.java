package com.deepcommerce.detection.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "device_fingerprints", indexes = {
    @Index(name = "idx_fp_hash", columnList = "fingerprint")
})
@EqualsAndHashCode(callSuper = true)
public class DeviceFingerprint extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fingerprint", length = 256)
    private String fingerprint;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(name = "screen_resolution", length = 32)
    private String screenResolution;

    @Column(name = "trust_level", length = 16)
    private String trustLevel;
}
