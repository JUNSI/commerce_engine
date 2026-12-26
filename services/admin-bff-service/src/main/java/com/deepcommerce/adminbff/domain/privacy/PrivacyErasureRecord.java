package com.deepcommerce.adminbff.domain.privacy;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "privacy_erasure_records", uniqueConstraints = {
    @UniqueConstraint(name = "uk_privacy_erasure_no", columnNames = "erasure_no")
})
public class PrivacyErasureRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "erasure_no", nullable = false, unique = true, length = 64)
    private String erasureNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "customer_id", nullable = false, length = 128)
    private String customerId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(length = 512)
    private String reason;

    @Column(name = "requested_by", length = 128)
    private String requestedBy;

    @Column(name = "details_json", columnDefinition = "TEXT")
    private String detailsJson;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
