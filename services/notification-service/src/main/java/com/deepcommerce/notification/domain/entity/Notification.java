package com.deepcommerce.notification.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "notifications")
@EqualsAndHashCode(callSuper = true)
public class Notification extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notification_no", nullable = false, unique = true, length = 32)
    private String notificationNo;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "order_no", length = 32)
    private String orderNo;

    @Column(nullable = false, length = 16)
    private String channel;

    @Column(name = "template_code", length = 32)
    private String templateCode;

    @Column(nullable = false, length = 128)
    private String recipient;

    @Column(length = 256)
    private String subject;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(name = "variables_json", columnDefinition = "TEXT")
    private String variablesJson;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "retry_count", nullable = false)
    private Integer retryCount = 0;

    @Column(name = "max_retries", nullable = false)
    private Integer maxRetries = 3;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "external_message_id", length = 64)
    private String externalMessageId;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
