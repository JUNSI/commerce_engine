package com.deepcommerce.apps.management.ciam;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "customer_otp_challenges", uniqueConstraints = {
    @UniqueConstraint(name = "uk_otp_challenge", columnNames = "challenge_id")
}, indexes = {
    @Index(name = "idx_otp_phone", columnList = "tenant_id,phone,created_at")
})
public class CustomerOtpChallenge {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "challenge_id", nullable = false, unique = true, length = 64)
    private String challengeId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Convert(converter = com.deepcommerce.apps.management.pii.EncryptedStringConverter.class)
    @Column(nullable = false, length = 512)
    private String phone;

    @Column(name = "phone_hash", nullable = false, length = 64)
    private String phoneHash;

    @Column(name = "customer_id", length = 128)
    private String customerId;

    @Column(nullable = false, length = 32)
    private String purpose;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    private Integer maxAttempts = 5;

    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    @Column(name = "step_up_token", length = 128)
    private String stepUpToken;

    @Column(name = "step_up_expires_at")
    private LocalDateTime stepUpExpiresAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
