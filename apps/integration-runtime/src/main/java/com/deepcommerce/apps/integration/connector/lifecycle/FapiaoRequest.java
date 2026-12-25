package com.deepcommerce.apps.integration.connector.lifecycle;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "integration_fapiao_requests", uniqueConstraints = {
    @UniqueConstraint(name = "uk_fapiao_request_no", columnNames = "request_no")
}, indexes = {
    @Index(name = "idx_fapiao_tenant_order", columnList = "tenant_id,order_no"),
    @Index(name = "idx_fapiao_status", columnList = "tenant_id,status")
})
public class FapiaoRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_no", nullable = false, unique = true, length = 64)
    private String requestNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(length = 256)
    private String title;

    @Column(name = "tax_no_masked", length = 64)
    private String taxNoMasked;

    @Column(precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(length = 8)
    private String currency;

    @Column(length = 64)
    private String provider;

    @Column(name = "provider_fapiao_no", length = 128)
    private String providerFapiaoNo;

    @Column(name = "provider_reference", length = 128)
    private String providerReference;

    @Column(name = "original_fapiao_no", length = 128)
    private String originalFapiaoNo;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "idempotency_key", length = 160)
    private String idempotencyKey;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "download_count")
    private Integer downloadCount = 0;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "red_flushed_at")
    private LocalDateTime redFlushedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (downloadCount == null) downloadCount = 0;
    }

    @PreUpdate
    void preUpdate() { updatedAt = LocalDateTime.now(); }
}
