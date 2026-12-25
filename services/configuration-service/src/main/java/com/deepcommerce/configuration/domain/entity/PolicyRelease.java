package com.deepcommerce.configuration.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * A versioned, scoped management policy release.
 *
 * <p>Drafts and approved/prepared releases are isolated from the active
 * publication. Activation produces an immutable signed manifest which runtime
 * consumers can verify offline.</p>
 */
@Entity
@Table(name = "policy_releases")
@Data
public class PolicyRelease {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "release_no", nullable = false, unique = true, length = 64)
    private String releaseNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(length = 64)
    private String channel;

    @Column(name = "store_code", length = 64)
    private String storeCode;

    @Column(nullable = false, length = 24)
    private String status = "DRAFT";

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "content_json", nullable = false, columnDefinition = "LONGTEXT")
    private String contentJson;

    @Column(name = "manifest_json", nullable = false, columnDefinition = "LONGTEXT")
    private String manifestJson = "";

    @Column(name = "manifest_signature", nullable = false, length = 512)
    private String manifestSignature = "";

    @Column(name = "parent_release_id")
    private Long parentReleaseId;

    @Column(name = "created_by", nullable = false, length = 128)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "approved_by", length = 128)
    private String approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "baseline_release_no", length = 64)
    private String baselineReleaseNo;

    @Column(name = "baseline_content_hash", length = 64)
    private String baselineContentHash;

    @Column(name = "validated_by", length = 128)
    private String validatedBy;

    @Column(name = "validated_at")
    private LocalDateTime validatedAt;

    @Column(name = "readiness_json", columnDefinition = "TEXT")
    private String readinessJson;

    @Column(name = "rejected_by", length = 128)
    private String rejectedBy;

    @Column(name = "rejected_at")
    private LocalDateTime rejectedAt;

    @Column(name = "rejection_reason", length = 1024)
    private String rejectionReason;

    @Version
    private Long version = 0L;

    @Transient
    private Integer approvalCount;

    @Transient
    private Integer requiredApprovals;

    @Transient
    private java.util.List<java.util.Map<String, Object>> approvals;

    @PrePersist
    void applyDefaults() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (status == null) {
            status = "DRAFT";
        }
        if (manifestJson == null) {
            manifestJson = "";
        }
        if (manifestSignature == null) {
            manifestSignature = "";
        }
    }
}
