package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * CRM 同步记录 — 跟踪客户/联系人、标签、事件等数据同步状态。
 */
@Data
@Entity
@Table(name = "crm_sync_records")
public class CrmSyncRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "sku", length = 64)
    private String sku;

    @Column(name = "vendor", nullable = false, length = 64)
    private String vendor;

    /** syncType: CONTACT_SYNC, TAG_SYNC, EVENT_SYNC, CAMPAIGN_SEND, PRODUCT_SYNC */
    @Column(name = "sync_type", length = 32)
    private String syncType;

    /** status: PENDING, SYNCING, SUCCESS, FAILED, RETRYING, CANCELLED */
    @Column(name = "status", length = 32)
    private String status;

    @Column(name = "direction", length = 16)
    private String direction;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "retry_count")
    private Integer retryCount;

    @Column(name = "payload", length = 4000)
    private String payload;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
