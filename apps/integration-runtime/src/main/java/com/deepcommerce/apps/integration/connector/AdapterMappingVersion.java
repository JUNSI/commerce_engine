package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Versioned adapter field mapping. Draft -> approved -> active -> retired lifecycle with
 * maker-checker separation and immutable version history. Active mapping is scoped by
 * tenant/Maison/provider/direction/mappingKey.
 */
@Data
@Entity
@Table(name = "integration_adapter_mappings", uniqueConstraints = {
    @UniqueConstraint(name = "uk_adapter_mapping_version",
        columnNames = {"tenant_id", "maison_id", "provider", "direction", "mapping_key", "version_no"})
}, indexes = {
    @Index(name = "idx_adapter_mapping_status", columnList = "tenant_id,provider,direction,status")
})
public class AdapterMappingVersion {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(nullable = false, length = 32)
    private String direction;

    @Column(name = "mapping_key", nullable = false, length = 128)
    private String mappingKey;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "mapping_json", nullable = false, columnDefinition = "TEXT")
    private String mappingJson;

    @Column(nullable = false, length = 64)
    private String checksum;

    @Column(name = "created_by", length = 128)
    private String createdBy;

    @Column(name = "approved_by", length = 128)
    private String approvedBy;

    @Column(name = "activated_by", length = 128)
    private String activatedBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "retired_at")
    private LocalDateTime retiredAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
