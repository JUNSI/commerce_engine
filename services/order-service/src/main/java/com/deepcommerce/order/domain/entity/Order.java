package com.deepcommerce.order.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Entity
@Table(name = "orders")
@EqualsAndHashCode(callSuper = true)
public class Order extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, unique = true)
    private String orderNo;

    @Column(name = "external_order_number")
    private String externalOrderNumber;

    @Column(name = "channel", length = 16)
    private String channel;

    @Column(name = "store_code", length = 32)
    private String storeCode;

    @Column(name = "boutique_code", length = 32)
    private String boutiqueCode;

    @Column(nullable = false)
    private String status;


    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "customer_external_id", length = 64)
    private String customerExternalId;

    @Column(name = "sales_rep_legacy_id", length = 64)
    private String salesRepLegacyId;

    @Column(name = "guest")
    private Boolean guest;

    @Column(name = "corporate_order")
    private Boolean corporateOrder;

    @Column(name = "draft_order")
    private Boolean draftOrder = false;

    @Column(name = "draft_step", length = 32)
    private String draftStep;

    @Column(name = "pos_id", length = 32)
    private String posId;

    @Column(name = "ecom_manager_decision", length = 16)
    private String ecomManagerDecision;

    @Column(name = "ecom_manager_comment", length = 512)
    private String ecomManagerComment;

    @Column(name = "ecom_manager_validation_date")
    private Instant ecomManagerValidationDate;

    @Column(name = "risk_decision", length = 16)
    private String riskDecision;

    @Column(name = "risk_reviewer", length = 64)
    private String riskReviewer;

    @Column(name = "risk_review_at")
    private Instant riskReviewAt;

    @Column(name = "total_amount", nullable = false)
    private BigDecimal totalAmount;

    @Column(nullable = false, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "estimated_delivery_date")
    private java.time.LocalDate estimatedDeliveryDate;

    @Column(name = "requested_delivery_date")
    private java.time.LocalDate requestedDeliveryDate;

    @Column(name = "previous_order_number", length = 32)
    private String previousOrderNumber;

    @Column(name = "return_number", length = 32)
    private String returnNumber;

    @Column(name = "oms_id", length = 64)
    private String omsId;

    @Column(name = "legacy_number", length = 64)
    private String legacyNumber;

    @Column(name = "block_picking")
    private Boolean blockPicking = false;

    @Column(name = "pay_expire_at")
    private Instant payExpireAt;

    @Column(name = "source_system", length = 32)
    private String sourceSystem;

    @Column(name = "is_deleted")
    private Boolean isDeleted = false;

    @Column(name = "order_type", length = 24)
    private String orderType = "STANDARD";

    @Column(name = "deposit_amount", precision = 12, scale = 2)
    private BigDecimal depositAmount;

    @Column(name = "deposit_paid")
    private Boolean depositPaid = false;

    @Column(name = "final_amount", precision = 12, scale = 2)
    private BigDecimal finalAmount;

    @Column(name = "final_paid")
    private Boolean finalPaid = false;

    @Column(name = "deposit_due_at")
    private Instant depositDueAt;

    @Column(name = "final_due_at")
    private Instant finalDueAt;

    @Column(name = "applied_campaign_no", length = 32)
    private String appliedCampaignNo;

    @Column(name = "crm_identity_verified")
    private Boolean crmIdentityVerified;

    @Column(name = "crm_identity_id", length = 128)
    private String crmIdentityId;

    @Column(name = "crm_identity_reason", length = 512)
    private String crmIdentityReason;

    @Column(name = "notification_channel", length = 32)
    private String notificationChannel;

    @Column(name = "notification_recipient", length = 256)
    private String notificationRecipient;

    @Column(name = "notification_locale", length = 16)
    private String notificationLocale;

    @Column(name = "shipping_address_json", columnDefinition = "TEXT")
    private String shippingAddressJson;
}
