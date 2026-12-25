package com.deepcommerce.apps.management.flags;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "feature_flag_overrides", uniqueConstraints = {
    @UniqueConstraint(name = "uk_feature_override",
        columnNames = {"tenant_id", "maison_id", "channel", "flag_key"})
})
public class FeatureFlagOverride {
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

    @Column(nullable = false)
    private Boolean enabled = false;

    @Column(name = "kill_switch", nullable = false)
    private Boolean killSwitch = false;

    @Column(name = "rollout_percentage", nullable = false)
    private Integer rolloutPercentage = 0;

    @Column(columnDefinition = "TEXT")
    private String whitelist;

    @Column(nullable = false)
    private Integer version = 1;

    @Column(name = "updated_by", length = 128)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
        if (enabled == null) enabled = false;
        if (killSwitch == null) killSwitch = false;
        if (rolloutPercentage == null) rolloutPercentage = 0;
    }
}
