package com.deepcommerce.apps.integration.connector.lifecycle;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "integration_customer_projections", uniqueConstraints = {
    @UniqueConstraint(name = "uk_crm_projection", columnNames = {"tenant_id", "maison_id", "customer_id"})
})
public class CustomerProjection {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "customer_id", nullable = false, length = 128)
    private String customerId;

    @Column(name = "crm_identity_id", length = 128)
    private String crmIdentityId;

    @Column(name = "display_name", length = 256)
    private String displayName;

    @Column(length = 64)
    private String tier;

    @Column(name = "phone_masked", length = 64)
    private String phoneMasked;

    @Column(name = "email_masked", length = 256)
    private String emailMasked;

    @Column(name = "consent_status", length = 32)
    private String consentStatus;

    @Column(name = "consent_json", columnDefinition = "TEXT")
    private String consentJson;

    @Column(name = "source_system", length = 64)
    private String sourceSystem;

    @Column(name = "entity_version", length = 64)
    private String entityVersion;

    @Column(name = "synced_at")
    private LocalDateTime syncedAt;

    @Column(nullable = false)
    private Boolean stale = false;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
        if (stale == null) stale = false;
    }
}
