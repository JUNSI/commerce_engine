package com.deepcommerce.adminbff.domain.approval;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Central high-risk operation approval request with threshold evaluation, maker-checker
 * separation, expiry and optional time-bound break-glass audit. Domain runtimes remain
 * responsible for enforcing approval on their own high-risk actions.
 */
@Data
@Entity
@Table(name = "high_risk_approvals", uniqueConstraints = {
    @UniqueConstraint(name = "uk_high_risk_approval_no", columnNames = "request_no")
}, indexes = {
    @Index(name = "idx_high_risk_target", columnList = "action_type,target_type,target_id"),
    @Index(name = "idx_high_risk_status", columnList = "status")
})
public class HighRiskApproval {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, length = 64)
    private String requestNo;

    @Column(name = "action_type", nullable = false, length = 64)
    private String actionType;

    @Column(name = "target_type", nullable = false, length = 64)
    private String targetType;

    @Column(name = "target_id", nullable = false, length = 128)
    private String targetId;

    @Column(precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(length = 8)
    private String currency;

    @Column(length = 512)
    private String reason;

    @Column(name = "threshold_amount", precision = 18, scale = 2)
    private BigDecimal thresholdAmount;

    @Column(nullable = false, length = 64)
    private String requester;

    @Column(length = 64)
    private String approver;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "break_glass", nullable = false)
    private Boolean breakGlass = false;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    @Column(name = "requested_at")
    private LocalDateTime requestedAt;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (requestedAt == null) requestedAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
