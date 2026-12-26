package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * R2.3 local staff identity synchronized from MyAccess (SCIM/webhook push).
 * Keyed by the external MyAccess identifier; upserts are idempotent.
 */
@Entity
@Table(name = "staff_identities")
@Data
public class StaffIdentity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "external_id", nullable = false, unique = true, length = 128)
    private String externalId;

    @Column(nullable = false, length = 128)
    private String username;

    @Column(nullable = false)
    private Boolean active = Boolean.TRUE;

    @Column(nullable = false, length = 32)
    private String source = "MYACCESS";

    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
