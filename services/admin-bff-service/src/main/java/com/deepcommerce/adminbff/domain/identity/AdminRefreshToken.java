package com.deepcommerce.adminbff.domain.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "admin_refresh_tokens", uniqueConstraints = {
    @UniqueConstraint(name = "uk_admin_refresh_hash", columnNames = "token_hash")
})
public class AdminRefreshToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @Column(length = 64)
    private String jti;

    @Column(length = 128)
    private String subject;

    @Column(length = 128)
    private String username;

    @Column(name = "roles_json", columnDefinition = "TEXT")
    private String rolesJson;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    private Boolean revoked = false;

    @Column(name = "revoked_reason", length = 256)
    private String revokedReason;

    @Column(name = "rotated_to_hash", length = 128)
    private String rotatedToHash;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (issuedAt == null) issuedAt = LocalDateTime.now();
        if (revoked == null) revoked = false;
    }
}
