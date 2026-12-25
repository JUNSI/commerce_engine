package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "channel_clients", uniqueConstraints = {
    @UniqueConstraint(name = "uk_channel_client", columnNames = "client_id")
})
public class ChannelClient {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false, unique = true, length = 64)
    private String clientId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(nullable = false, length = 64)
    private String channel;

    @Column(name = "partner_id", length = 64)
    private String partnerId;

    @Column(name = "store_scope", length = 512)
    private String storeScope;

    @Column(length = 512)
    private String scopes;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "secret_hash", nullable = false, length = 128)
    private String secretHash;

    @Column(name = "quota_per_minute", nullable = false)
    private Integer quotaPerMinute = 600;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
