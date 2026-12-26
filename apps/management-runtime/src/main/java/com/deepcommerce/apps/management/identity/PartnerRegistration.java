package com.deepcommerce.apps.management.identity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "partner_registrations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_partner_registration", columnNames = "partner_id")
})
public class PartnerRegistration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "partner_id", nullable = false, unique = true, length = 64)
    private String partnerId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(length = 512)
    private String scopes;

    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    @Column(name = "approved_by", length = 128)
    private String approvedBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); updatedAt = createdAt; }

    @PreUpdate
    void preUpdate() { updatedAt = LocalDateTime.now(); }
}
