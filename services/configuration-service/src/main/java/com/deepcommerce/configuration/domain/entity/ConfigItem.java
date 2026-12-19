package com.deepcommerce.configuration.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "config_items")
@Data
public class ConfigItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "scope_level", nullable = false, length = 16)
    private String scopeLevel;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "channel_type", length = 24)
    private String channelType;

    @Column(name = "channel_instance", length = 64)
    private String channelInstance;

    @Column(name = "boutique_code", length = 64)
    private String boutiqueCode;

    @Column(name = "config_key", nullable = false, length = 128)
    private String configKey;

    @Column(name = "config_value", nullable = false, length = 512)
    private String configValue;

    private Boolean locked = false;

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
