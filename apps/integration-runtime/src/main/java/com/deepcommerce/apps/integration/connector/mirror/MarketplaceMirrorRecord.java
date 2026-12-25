package com.deepcommerce.apps.integration.connector.mirror;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "integration_marketplace_mirror_records", uniqueConstraints = {
    @UniqueConstraint(name = "uk_marketplace_mirror",
        columnNames = {"tenant_id", "maison_id", "record_type", "external_id"})
}, indexes = {
    @Index(name = "idx_marketplace_mirror_type", columnList = "tenant_id,maison_id,record_type")
})
public class MarketplaceMirrorRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "record_type", nullable = false, length = 32)
    private String recordType;

    @Column(name = "external_id", nullable = false, length = 128)
    private String externalId;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(length = 64)
    private String channel;

    @Column(length = 64)
    private String status;

    @Column(name = "entity_version", length = 64)
    private String entityVersion;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(nullable = false)
    private Boolean stale = false;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "synced_at")
    private LocalDateTime syncedAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
        if (stale == null) stale = false;
    }
}
