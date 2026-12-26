package com.deepcommerce.adminbff.domain.security;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Identity revocation fact pushed by MyAccess/SCIM lifecycle events. A revoked subject
 * or username is rejected at authentication even if a previously issued JWT is still
 * cryptographically valid.
 */
@Entity
@Table(name = "revoked_identities", indexes = {
    @Index(name = "idx_revoked_subject", columnList = "subject"),
    @Index(name = "idx_revoked_username", columnList = "username")
})
@Data
public class RevokedIdentity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 128)
    private String subject;

    @Column(length = 128)
    private String username;

    @Column(name = "external_id", length = 128)
    private String externalId;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(length = 256)
    private String reason;

    @Column(name = "revoked_at", nullable = false)
    private LocalDateTime revokedAt;

    @Column(name = "revoked_by", length = 128)
    private String revokedBy;

    @PrePersist
    void prePersist() {
        if (revokedAt == null) revokedAt = LocalDateTime.now();
    }
}
