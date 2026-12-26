package com.deepcommerce.apps.management.notification;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * R2.4 notification ledger record embedded in the management runtime.
 *
 * <p>Records are created as {@code PENDING} only. A record is never marked {@code SENT}
 * without a real provider delivery confirmation; provider transport is wired separately
 * behind {@code ce.notification.enabled} plus {@code ce.notification.endpoint}.</p>
 */
@Entity
@Table(name = "notification_records")
@Data
public class NotificationRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notification_no", nullable = false, unique = true, length = 64)
    private String notificationNo;

    @Column(name = "tenant_id", length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(nullable = false, length = 256)
    private String recipient;

    @Column(length = 256)
    private String subject;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "reference_no", length = 64)
    private String referenceNo;

    @Column(nullable = false, length = 24)
    private String status = "PENDING";

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "provider_reference", length = 128)
    private String providerReference;

    @Column(name = "template_code", length = 64)
    private String templateCode;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "provider_status", length = 32)
    private String providerStatus;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "receipt_detail", length = 512)
    private String receiptDetail;

    @Column(name = "created_by", length = 128)
    private String createdBy;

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
