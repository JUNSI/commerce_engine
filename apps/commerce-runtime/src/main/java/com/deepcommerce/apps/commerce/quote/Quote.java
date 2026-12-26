package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "quotes")
@Data
public class Quote {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "quote_no", nullable = false, unique = true, length = 64)
    private String quoteNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(length = 32)
    private String channel;

    @Column(name = "channel_instance", length = 64)
    private String channelInstance;

    @Column(name = "store_code", length = 64)
    private String storeCode;

    @Column(name = "boutique_code", length = 64)
    private String boutiqueCode;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "customer_tier", length = 32)
    private String customerTier;

    @Column(name = "cart_id", length = 64)
    private String cartId;

    @Column(name = "checkout_cart_id", length = 64)
    private String checkoutCartId;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalAmount;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(length = 64)
    private String source;

    @Column(name = "price_source_version", length = 64)
    private String priceSourceVersion;

    @Column(name = "rounding_mode", length = 16)
    private String roundingMode;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "snapshot_json", nullable = false, columnDefinition = "LONGTEXT")
    private String snapshotJson;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "policy_release_id", length = 64)
    private String policyReleaseId;

    @Column(name = "policy_version", length = 128)
    private String policyVersion;

    @Column(name = "policy_manifest_json", columnDefinition = "LONGTEXT")
    private String policyManifestJson;

    @Column(name = "policy_manifest_signature", length = 512)
    private String policyManifestSignature;

    @Column(name = "policy_expires_at")
    private LocalDateTime policyExpiresAt;

    @Column(name = "policy_verified_at")
    private LocalDateTime policyVerifiedAt;

    @Column(name = "policy_source", length = 32)
    private String policySource;

    @Column(name = "customization_json", columnDefinition = "LONGTEXT")
    private String customizationJson;

    @Version
    private Long version = 0L;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
