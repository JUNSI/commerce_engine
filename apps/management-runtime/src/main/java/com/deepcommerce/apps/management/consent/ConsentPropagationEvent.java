package com.deepcommerce.apps.management.consent;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "consent_propagation_events", indexes = {
    @Index(name = "idx_consent_prop_subject", columnList = "tenant_id,subject,created_at")
})
public class ConsentPropagationEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(nullable = false, length = 128)
    private String subject;

    @Column(length = 32)
    private String channel;

    @Column(length = 256)
    private String recipient;

    @Column(length = 32)
    private String purpose;

    @Column(name = "consent_status", nullable = false, length = 16)
    private String consentStatus;

    @Column(nullable = false, length = 32)
    private String target;

    @Column(nullable = false, length = 32)
    private String outcome;

    @Column(length = 512)
    private String detail;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() { if (createdAt == null) createdAt = LocalDateTime.now(); }
}
