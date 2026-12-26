package com.deepcommerce.apps.integration.connector.lifecycle;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "integration_sync_conflicts", indexes = {
    @Index(name = "idx_sync_conflict_scope", columnList = "tenant_id,maison_id,domain")
})
public class SyncConflict {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(nullable = false, length = 64)
    private String domain;

    @Column(name = "source_id", nullable = false, length = 128)
    private String sourceId;

    @Column(name = "existing_version", length = 64)
    private String existingVersion;

    @Column(name = "incoming_version", length = 64)
    private String incomingVersion;

    @Column(nullable = false, length = 64)
    private String resolution;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
