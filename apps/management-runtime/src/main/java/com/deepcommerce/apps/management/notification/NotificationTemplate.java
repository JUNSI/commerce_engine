package com.deepcommerce.apps.management.notification;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "notification_templates", uniqueConstraints = {
    @UniqueConstraint(name = "uk_notification_template_version",
        columnNames = {"tenant_id", "maison_id", "template_code", "channel", "locale", "version_no"})
}, indexes = {
    @Index(name = "idx_notification_template_active", columnList = "tenant_id,maison_id,template_code,channel,locale,status")
})
public class NotificationTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, length = 64)
    private String maisonId;

    @Column(name = "template_code", nullable = false, length = 64)
    private String templateCode;

    @Column(nullable = false, length = 32)
    private String channel;

    @Column(nullable = false, length = 16)
    private String locale;

    @Column(nullable = false)
    private Integer versionNo;

    @Column(name = "subject_template", length = 512)
    private String subjectTemplate;

    @Column(name = "content_template", nullable = false, columnDefinition = "TEXT")
    private String contentTemplate;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "created_by", length = 128)
    private String createdBy;

    @Column(name = "approved_by", length = 128)
    private String approvedBy;

    @Column(name = "activated_by", length = 128)
    private String activatedBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "retired_at")
    private LocalDateTime retiredAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
