package com.deepcommerce.apps.integration.sync;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Durable cursor/checkpoint and outcome fact for external sync workers
 * (OCP/BTQ master data, Marketplace read-only orders).
 */
@Entity
@Table(name = "integration_sync_checkpoints", uniqueConstraints = {
    @UniqueConstraint(name = "uk_sync_checkpoint_scope",
        columnNames = {"tenant_id", "maison_id", "sync_key"})
})
@Data
public class IntegrationSyncCheckpoint {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "sync_key", nullable = false, length = 64)
    private String syncKey;

    @Column(length = 512)
    private String cursor;

    @Column(name = "last_status", nullable = false, length = 32)
    private String lastStatus = "IDLE";

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "items_synced")
    private Long itemsSynced = 0L;

    @Column(name = "stale_before", length = 64)
    private String staleBefore;

    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
