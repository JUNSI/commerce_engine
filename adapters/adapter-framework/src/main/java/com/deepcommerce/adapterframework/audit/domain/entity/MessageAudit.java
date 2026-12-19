package com.deepcommerce.adapterframework.audit.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * Adapter message audit record retained for 30 days.
 */
@Entity
@Table(name = "message_audits", indexes = {
        @Index(name = "idx_audit_vendor", columnList = "vendor"),
        @Index(name = "idx_audit_tenant", columnList = "tenantId"),
        @Index(name = "idx_audit_biz_key", columnList = "bizKey"),
        @Index(name = "idx_audit_created", columnList = "createdAt")
})
@Data
public class MessageAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 64)
    private String tenantId;

    @Column(nullable = false, length = 64)
    private String vendor;

    @Column(nullable = false, length = 32)
    private String direction; // IN / OUT

    @Column(nullable = false, length = 64)
    private String bizKey;

    @Column(length = 32)
    private String operation;

    @Lob
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String payload;

    @Column(length = 64)
    private String payloadHash;

    @Lob
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    private String responsePayload;

    @Column(length = 16)
    private String status; // SUCCESS / ERROR / TIMEOUT

    @Column(length = 512)
    private String errorMessage;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
