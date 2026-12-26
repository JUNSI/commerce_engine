package com.deepcommerce.apps.integration.connector;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "inventory_sellable_projections", uniqueConstraints = {
    @UniqueConstraint(name = "uk_sellable_scope",
        columnNames = {"tenant_id", "maison_id", "market_id", "selling_entity_id", "node_code", "channel", "sku"})
})
@Data
public class InventorySellableProjection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "market_id", nullable = false, length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", nullable = false, length = 64)
    private String sellingEntityId;

    @Column(name = "connector_id", nullable = false, length = 64)
    private String connectorId;

    @Column(name = "node_code", nullable = false, length = 64)
    private String nodeCode;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false)
    private Boolean available = false;

    @Column(nullable = false)
    private Integer quantity = 0;

    @Column(nullable = false, length = 64)
    private String source;

    @Column(nullable = false, length = 64)
    private String version;

    @Column(name = "observed_at", nullable = false)
    private LocalDateTime observedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private Boolean simulated = true;

    @Column(length = 512)
    private String message;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
