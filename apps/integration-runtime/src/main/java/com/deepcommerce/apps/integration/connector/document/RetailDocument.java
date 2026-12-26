package com.deepcommerce.apps.integration.connector.document;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Active-runtime retail document / certificate record (certificates, receipts, invoices
 * and other customer-facing documents). Integration-runtime is the single writer.
 */
@Data
@Entity
@Table(name = "integration_retail_documents", uniqueConstraints = {
    @UniqueConstraint(name = "uk_retail_document_no", columnNames = "document_no"),
    @UniqueConstraint(name = "uk_retail_document_verify_code", columnNames = "verify_code")
}, indexes = {
    @Index(name = "idx_retail_document_tenant_order", columnList = "tenant_id,order_no"),
    @Index(name = "idx_retail_document_tenant_customer", columnList = "tenant_id,customer_id"),
    @Index(name = "idx_retail_document_status", columnList = "tenant_id,status")
})
public class RetailDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_no", nullable = false, length = 64)
    private String documentNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "document_type", nullable = false, length = 32)
    private String documentType;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "customer_id", length = 128)
    private String customerId;

    @Column(name = "store_code", length = 64)
    private String storeCode;

    @Column(length = 256)
    private String title;

    @Column(name = "content_json", columnDefinition = "TEXT")
    private String contentJson;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "verify_code", nullable = false, length = 64)
    private String verifyCode;

    @Column(nullable = false, length = 32)
    private String status = "ISSUED";

    @Column(name = "download_count", nullable = false)
    private Integer downloadCount = 0;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "voided_at")
    private LocalDateTime voidedAt;

    @Column(name = "void_reason", length = 512)
    private String voidReason;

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
