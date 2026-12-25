package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/** One-time OIDC authorization state + PKCE verifier + nonce (replay protection). */
@Entity
@Table(name = "social_login_states", uniqueConstraints = {
    @UniqueConstraint(name = "uk_social_login_state", columnNames = "state")
})
@Data
public class SocialLoginState {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String state;

    @Column(nullable = false, length = 128)
    private String nonce;

    @Column(name = "code_verifier", nullable = false, length = 256)
    private String codeVerifier;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(name = "redirect_uri", nullable = false, length = 512)
    private String redirectUri;

    @Column(nullable = false)
    private Boolean consumed = false;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
