package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "runtime_policy_snapshots", uniqueConstraints = {
    @UniqueConstraint(name = "uk_runtime_policy_release", columnNames = "release_no")
}, indexes = {
    @Index(name = "idx_runtime_policy_scope", columnList = "scope_key,verified_at")
})
@Data
public class RuntimePolicySnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "release_no", nullable = false, length = 64)
    private String releaseNo;

    @Column(name = "scope_key", nullable = false, length = 256)
    private String scopeKey;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "content_json", nullable = false, columnDefinition = "LONGTEXT")
    private String contentJson;

    @Column(name = "manifest_json", nullable = false, columnDefinition = "LONGTEXT")
    private String manifestJson;

    @Column(name = "manifest_signature", nullable = false, length = 512)
    private String manifestSignature;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "verified_at", nullable = false)
    private LocalDateTime verifiedAt;

    @Column(nullable = false, length = 32)
    private String source;

    @Column(nullable = false)
    private Boolean revoked = false;
}
