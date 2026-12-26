package com.deepcommerce.configuration.domain.ownership;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "config_entry_ownership", uniqueConstraints = @UniqueConstraint(
        name = "uk_config_draft_scope_key", columnNames = {"tenant_id", "maison_id", "config_key"}))
public class ConfigEntryOwnership {
    @Id
    @Column(name = "config_entry_id", updatable = false)
    private Long configEntryId;

    @Column(name = "tenant_id", nullable = false, updatable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, updatable = false, length = 64)
    private String maisonId;

    @Column(name = "config_key", nullable = false, updatable = false)
    private String configKey;

    @Version
    private Long version;

    protected ConfigEntryOwnership() {
    }

    public ConfigEntryOwnership(Long configEntryId, ConfigurationDraftScope scope, String configKey) {
        this.configEntryId = Objects.requireNonNull(configEntryId, "configEntryId");
        this.tenantId = scope.tenant().value();
        this.maisonId = scope.maison().value();
        this.configKey = Objects.requireNonNull(configKey, "configKey");
    }
}
