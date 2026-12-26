package com.deepcommerce.apps.integration.masterdata;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Read-only snapshot of an external master-data record (SAP product/store/legal entity,
 * CRM customer/campaign/care ticket, OMS store/inventory reference).
 *
 * <p>The external system remains the source of truth. Records are populated by future
 * adapter sync jobs and exposed read-only; no public API writes this table.</p>
 */
@Entity
@Table(name = "master_data_projections")
@Data
public class MasterDataProjection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "domain", nullable = false, length = 64)
    private String domain;

    @Column(name = "source_system", nullable = false, length = 64)
    private String sourceSystem;

    @Column(name = "source_id", nullable = false, length = 255)
    private String sourceId;

    @Column(name = "entity_version", length = 128)
    private String entityVersion;

    @Column(name = "payload_json", nullable = false, columnDefinition = "LONGTEXT")
    private String payloadJson;

    @Column(name = "synced_at")
    private LocalDateTime syncedAt;

    @Column(name = "sync_status", nullable = false, length = 32)
    private String syncStatus = "SYNCED";

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
