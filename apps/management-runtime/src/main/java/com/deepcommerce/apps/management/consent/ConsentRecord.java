package com.deepcommerce.apps.management.consent;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Unified customer consent ledger fact (grant/withdraw) by tenant, subject/recipient,
 * channel and purpose. Latest fact controls notification/CRM/social propagation.
 */
@Data
@Entity
@Table(name = "consent_records", uniqueConstraints = {
    @UniqueConstraint(name = "uk_consent_scope", columnNames = {"tenant_id", "subject", "channel", "recipient", "purpose"})
}, indexes = {
    @Index(name = "idx_consent_recipient", columnList = "tenant_id,channel,recipient,purpose"),
    @Index(name = "idx_consent_subject", columnList = "tenant_id,subject")
})
public class ConsentRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(length = 128)
    private String subject;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(nullable = false, length = 256)
    private String recipient;

    @Column(nullable = false, length = 64)
    private String purpose;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "policy_version", length = 64)
    private String policyVersion;

    @Column(length = 512)
    private String evidence;

    @Column(name = "updated_by", length = 128)
    private String updatedBy;

    @Column(name = "effective_at")
    private LocalDateTime effectiveAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (effectiveAt == null) effectiveAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
