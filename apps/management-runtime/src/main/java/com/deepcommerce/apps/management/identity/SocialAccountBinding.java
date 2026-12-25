package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "social_account_bindings", uniqueConstraints = {
    @UniqueConstraint(name = "uk_social_binding_subject", columnNames = {"tenant_id", "provider", "provider_subject"})
}, indexes = {
    @Index(name = "idx_social_binding_customer", columnList = "tenant_id,customer_id,status")
})
public class SocialAccountBinding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "customer_id", nullable = false, length = 128)
    private String customerId;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(name = "provider_subject", nullable = false, length = 128)
    private String providerSubject;

    @Column(length = 128)
    private String openid;

    @Column(length = 128)
    private String unionid;

    @Column(length = 256)
    private String email;

    @Column(name = "display_name", length = 256)
    private String displayName;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "profile_consent", nullable = false)
    private Boolean profileConsent = true;

    @Column(name = "linked_at")
    private LocalDateTime linkedAt;

    @Column(name = "unlinked_at")
    private LocalDateTime unlinkedAt;

    @Column(name = "updated_by", length = 128)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now();
    }
}
