package com.deepcommerce.adminbff.domain.pdp;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "pdp_delegations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_pdp_delegation_no", columnNames = "delegation_no")
})
public class PdpDelegation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "delegation_no", nullable = false, unique = true, length = 64)
    private String delegationNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 128)
    private String delegator;

    @Column(nullable = false, length = 128)
    private String delegatee;

    @Column(nullable = false, length = 2048)
    private String permissions;

    @Column(name = "scope_json", columnDefinition = "TEXT")
    private String scopeJson;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoked_by", length = 128)
    private String revokedBy;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
