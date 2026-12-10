package com.deepcommerce.campaign.domain.ownership;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Sidecar ownership record for campaigns.
 */
@Entity
@Table(name = "campaign_ownership")
@Data
public class CampaignOwnership {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_id", nullable = false, unique = true)
    private Long campaignId;

    @Column(name = "campaign_code", nullable = false, length = 64)
    private String campaignCode;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
