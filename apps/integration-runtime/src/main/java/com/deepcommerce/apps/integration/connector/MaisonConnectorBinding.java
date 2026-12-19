package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "maison_connector_bindings")
@Data
public class MaisonConnectorBinding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "connector_type", nullable = false, length = 32)
    private String connectorType;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(name = "instance_id", length = 96)
    private String instanceId;

    private Boolean authorized = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
