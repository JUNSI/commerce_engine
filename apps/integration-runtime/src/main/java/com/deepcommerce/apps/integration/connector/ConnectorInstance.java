package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "connector_instances")
@Data
public class ConnectorInstance {
    @Id
    @Column(length = 96)
    private String id;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(nullable = false, length = 32)
    private String environment;

    @Column(length = 512)
    private String endpoint;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(length = 64)
    private String version;

    private Boolean simulated = true;

    /** Lifecycle enable/disable, independent of health status. */
    private Boolean enabled = true;

    @Column(name = "lifecycle_changed_at")
    private LocalDateTime lifecycleChangedAt;

    @Column(name = "lifecycle_changed_by", length = 128)
    private String lifecycleChangedBy;

    @Column(length = 64)
    private String provider;

    @Column(name = "mapping_profile", length = 64)
    private String mappingProfile;

    @Column(name = "auth_mode", length = 32)
    private String authMode = "NONE";

    @Column(name = "credential_ref", length = 256)
    private String credentialRef;

    @Column(name = "health_path", length = 256)
    private String healthPath = "/health";

    @Column(name = "timeout_ms")
    private Integer timeoutMs;

    @Column(name = "config_source", length = 32)
    private String configSource = "LEGACY";

    @Column(name = "config_version", length = 64)
    private String configVersion;

    @Column(name = "last_operation_action", length = 64)
    private String lastOperationAction;

    @Column(name = "last_operation_at")
    private LocalDateTime lastOperationAt;

    @Column(name = "last_operation_success")
    private Boolean lastOperationSuccess;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
