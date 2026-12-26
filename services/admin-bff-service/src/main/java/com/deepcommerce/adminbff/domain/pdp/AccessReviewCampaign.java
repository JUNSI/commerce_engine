package com.deepcommerce.adminbff.domain.pdp;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "access_review_campaigns", uniqueConstraints = {
    @UniqueConstraint(name = "uk_access_review_campaign_no", columnNames = "campaign_no")
})
public class AccessReviewCampaign {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_no", nullable = false, unique = true, length = 64)
    private String campaignNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(nullable = false, length = 24)
    private String status = "OPEN";

    @Column(name = "due_at")
    private LocalDateTime dueAt;

    @Column(name = "created_by", length = 128)
    private String createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "summary_json", columnDefinition = "TEXT")
    private String summaryJson;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
