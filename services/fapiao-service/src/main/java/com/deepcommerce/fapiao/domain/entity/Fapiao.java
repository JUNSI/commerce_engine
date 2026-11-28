package com.deepcommerce.fapiao.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "fapiaos")
@EqualsAndHashCode(callSuper = true)
public class Fapiao extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fapiao_no", nullable = false, unique = true, length = 32)
    private String fapiaoNo;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Column(nullable = false, length = 16)
    private String type;

    @Column(nullable = false, length = 128)
    private String title;

    @Column(name = "tax_no", length = 32)
    private String taxNo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(length = 128)
    private String email;

    @Column(length = 32)
    private String phone;

    @Column(name = "bank_name", length = 128)
    private String bankName;

    @Column(name = "bank_account", length = 32)
    private String bankAccount;

    @Column(name = "company_address", length = 256)
    private String companyAddress;

    @Column(name = "company_phone", length = 32)
    private String companyPhone;

    @Column(name = "items_json", columnDefinition = "TEXT")
    private String itemsJson;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "external_serial_no", length = 64)
    private String externalSerialNo;

    @Column(name = "external_pdf_url", length = 512)
    private String externalPdfUrl;

    @Column(nullable = false, length = 32)
    private String provider = "XFORCE";

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(name = "original_fapiao_no", length = 32)
    private String originalFapiaoNo;

    @Column(name = "red_flush_reason", length = 256)
    private String redFlushReason;
}
