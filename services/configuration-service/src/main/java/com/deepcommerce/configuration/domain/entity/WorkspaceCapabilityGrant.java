package com.deepcommerce.configuration.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "workspace_capability_grants")
@Data
public class WorkspaceCapabilityGrant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false, length = 64)
    private String workspaceId;

    @Column(name = "brand_id", length = 64)
    private String brandId;

    @Column(name = "feature_key", nullable = false, length = 64)
    private String featureKey;

    @Column(name = "feature_name", nullable = false, length = 128)
    private String featureName;

    @Column(name = "channel_type", nullable = false, length = 24)
    private String channelType;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 256)
    private String reason;

    @Column(name = "locked_reason", length = 256)
    private String lockedReason;

    @Column(length = 64)
    private String source;

    private Integer version = 1;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
