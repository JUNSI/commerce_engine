package com.deepcommerce.retaildocument.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "`retail-documents`")
@EqualsAndHashCode(callSuper = true)
public class RetailDocument extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "document_no", nullable = false, unique = true, length = 32)
    private String documentNo;

    @Column(name = "document_type", nullable = false, length = 16)
    private String documentType;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(name = "store_id", length = 32)
    private String storeId;

    @Column(name = "associate_id", length = 32)
    private String associateId;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(nullable = false, length = 4)
    private String currency = "CNY";

    @Column(name = "items_json", columnDefinition = "TEXT")
    private String itemsJson;

    @Column(name = "payments_json", columnDefinition = "TEXT")
    private String paymentsJson;

    @Column(name = "printed_at")
    private LocalDateTime printedAt;

    @Column(name = "print_count", nullable = false)
    private Integer printCount = 0;

    @Column(name = "emailed_at")
    private LocalDateTime emailedAt;

    @Column(name = "email_recipient", length = 128)
    private String emailRecipient;

    @Column(name = "pdf_url", length = 512)
    private String pdfUrl;

    @Column(name = "voided_at")
    private LocalDateTime voidedAt;

    @Column(name = "void_reason", length = 256)
    private String voidReason;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
