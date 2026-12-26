package com.deepcommerce.apps.commerce.customization;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "commerce_customization_requests", uniqueConstraints = {
    @UniqueConstraint(name = "uk_customization_request_no", columnNames = "request_no")
}, indexes = {
    @Index(name = "idx_customization_tenant_status", columnList = "tenant_id,status")
})
public class CustomizationRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, unique = true, length = 64)
    private String requestNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "order_no", length = 64)
    private String orderNo;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(name = "customization_json", nullable = false, columnDefinition = "TEXT")
    private String customizationJson;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "attachments_json", columnDefinition = "TEXT")
    private String attachmentsJson;

    @Column(name = "options_json", columnDefinition = "TEXT")
    private String optionsJson;

    @Column(name = "total_price", precision = 18, scale = 2)
    private BigDecimal totalPrice;

    @Column(length = 8)
    private String currency;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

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
    void preUpdate() { updatedAt = LocalDateTime.now(); }
}
