package com.deepcommerce.configuration.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Append-only audit trail for policy release lifecycle actions.
 */
@Entity
@Table(name = "policy_release_audit")
@Data
public class PolicyReleaseAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "release_no", nullable = false, length = 64)
    private String releaseNo;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(nullable = false, length = 128)
    private String actor;

    @Column(length = 1024)
    private String comment;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @PrePersist
    void applyDefaults() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
