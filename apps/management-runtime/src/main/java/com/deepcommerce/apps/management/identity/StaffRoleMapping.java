package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * R2.3 local staff → RBAC role mapping. Role keys must exist in the canonical
 * {@link com.deepcommerce.platform.security.role.Role} enum; unknown keys are rejected.
 */
@Entity
@Table(name = "staff_role_mappings")
@Data
public class StaffRoleMapping {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "external_id", nullable = false, length = 128)
    private String externalId;

    @Column(name = "role_key", nullable = false, length = 64)
    private String roleKey;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
