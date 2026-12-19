package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Explicit per-Maison authorization for an OMS connector. A connector is usable by a
 * Maison only when its active binding is authorized or an explicit authorization record
 * grants it; unlisted connectors are never implicitly authorized.
 */
@Entity
@Table(name = "oms_connector_authorizations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_oms_authorization_scope",
        columnNames = {"tenant_id", "maison_id", "connector_id"})
})
@Data
public class OmsConnectorAuthorization {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(nullable = false)
    private Boolean authorized = true;

    @Column(name = "authorization_source", nullable = false, length = 64)
    private String authorizationSource = "ADMIN";

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
