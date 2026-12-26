package com.deepcommerce.adminbff.domain.pdp;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "access_review_items", indexes = {
    @Index(name = "idx_access_review_items_campaign", columnList = "campaign_id,status")
})
public class AccessReviewItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_id", nullable = false)
    private Long campaignId;

    @Column(length = 128)
    private String subject;

    @Column(length = 128)
    private String username;

    @Column(length = 1024)
    private String roles;

    @Column(name = "permission_scope", length = 1024)
    private String permissionScope;

    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    @Column(length = 128)
    private String reviewer;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(length = 512)
    private String note;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
