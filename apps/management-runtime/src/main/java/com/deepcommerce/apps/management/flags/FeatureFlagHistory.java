package com.deepcommerce.apps.management.flags;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "feature_flag_history", indexes = {
    @Index(name = "idx_feature_history", columnList = "tenant_id,flag_key,created_at")
})
public class FeatureFlagHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(nullable = false, length = 64)
    private String channel;

    @Column(name = "flag_key", nullable = false, length = 128)
    private String flagKey;

    @Column(name = "version_no", nullable = false)
    private Integer versionNo;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(name = "snapshot_json", columnDefinition = "TEXT")
    private String snapshotJson;

    @Column(length = 128)
    private String actor;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
