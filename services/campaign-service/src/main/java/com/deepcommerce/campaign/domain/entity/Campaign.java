package com.deepcommerce.campaign.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "campaigns")
@EqualsAndHashCode(callSuper = true)
public class Campaign extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_no", nullable = false, unique = true, length = 32)
    private String campaignNo;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(nullable = false, length = 16)
    private String type;

    @Column(length = 512)
    private String description;

    @Column(name = "start_at", nullable = false)
    private LocalDateTime startAt;

    @Column(name = "end_at", nullable = false)
    private LocalDateTime endAt;

    @Column(name = "discount_type", length = 16)
    private String discountType;

    @Column(name = "discount_value", precision = 12, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "min_order_amount", precision = 12, scale = 2)
    private BigDecimal minOrderAmount;

    @Column(name = "max_discount_amount", precision = 12, scale = 2)
    private BigDecimal maxDiscountAmount;

    @Column(name = "applicable_skus", columnDefinition = "TEXT")
    private String applicableSkus;

    @Column(name = "applicable_categories", columnDefinition = "TEXT")
    private String applicableCategories;

    @Column(name = "customer_segments", columnDefinition = "TEXT")
    private String customerSegments;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "usage_count", nullable = false)
    private Integer usageCount = 0;

    @Column(name = "per_customer_limit")
    private Integer perCustomerLimit;

    @Column(nullable = false, length = 16)
    private String channel = "ALL";

    @Column(nullable = false)
    private Integer priority = 0;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "pre_sale", nullable = false)
    private Boolean preSale = false;

    @Column(name = "deposit_type", length = 16)
    private String depositType;

    @Column(name = "deposit_value", precision = 12, scale = 2)
    private BigDecimal depositValue;

    @Column(name = "deposit_due_days")
    private Integer depositDueDays;

    @Column(name = "final_payment_due_days")
    private Integer finalPaymentDueDays;

    @Column(name = "eligibility_rules", columnDefinition = "JSON")
    private String eligibilityRules;

    @Column(name = "applicable_boutiques", columnDefinition = "TEXT")
    private String applicableBoutiques;

    @Column(name = "review_status", nullable = false, length = 16)
    private String reviewStatus = "DRAFT";

    // ===== CMS-facing fields for multi-channel display =====

    @Column(name = "cover_image", length = 512)
    private String coverImage;

    @Column(name = "share_title", length = 128)
    private String shareTitle;

    @Column(name = "share_image", length = 512)
    private String shareImage;

    @Column(name = "share_desc", length = 256)
    private String shareDesc;

    @Column(name = "tags", columnDefinition = "TEXT")
    private String tags;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Column(name = "featured", nullable = false)
    private Boolean featured = false;

    @Column(name = "display_status", nullable = false, length = 16)
    private String displayStatus = "VISIBLE";

    @Column(name = "view_count", nullable = false)
    private Long viewCount = 0L;

    @Column(name = "enroll_count", nullable = false)
    private Integer enrollCount = 0;

    @Column(name = "enrollment_type", length = 16)
    private String enrollmentType = "NONE";

    @Column(name = "enrollment_start_at")
    private LocalDateTime enrollmentStartAt;

    @Column(name = "enrollment_end_at")
    private LocalDateTime enrollmentEndAt;

    @Column(name = "cms_page_url", length = 512)
    private String cmsPageUrl;
}
