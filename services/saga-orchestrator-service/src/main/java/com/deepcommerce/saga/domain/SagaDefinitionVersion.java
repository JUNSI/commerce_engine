package com.deepcommerce.saga.domain;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * Immutable version snapshot for a Saga definition. Draft saves only append/modify
 * DRAFT rows; ACTIVE rows represent the live runtime override in saga_definitions.
 */
@Entity
@Table(name = "saga_definition_versions",
    uniqueConstraints = @UniqueConstraint(name = "uk_saga_def_version", columnNames = {"saga_type", "version"}))
@Data
public class SagaDefinitionVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "saga_type", nullable = false, length = 64)
    private String sagaType;

    @Column(nullable = false)
    private Integer version;

    /** DRAFT, VALIDATED, APPROVED, PREPARED, ACTIVE, SUPERSEDED, INACTIVE, ARCHIVED */
    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "saga_name", length = 128)
    private String sagaName;

    @Column(length = 512)
    private String description;

    @Column(name = "trigger_events", length = 512)
    private String triggerEvents;

    @Column(name = "key_field", length = 128)
    private String keyField;

    @Column(name = "metadata_version", length = 64)
    private String metadataVersion;

    @Lob
    @Column(name = "yaml_content", nullable = false, columnDefinition = "TEXT")
    private String yamlContent;

    @Column(name = "content_hash", length = 128)
    private String contentHash;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "created_by", length = 255)
    private String createdBy;

    @Column(name = "updated_by", length = 255)
    private String updatedBy;

    @Column(name = "validated_by", length = 255)
    private String validatedBy;

    @Column(name = "validated_at")
    private LocalDateTime validatedAt;

    @Column(name = "approved_by", length = 255)
    private String approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "approval_comment", length = 1024)
    private String approvalComment;

    @Column(name = "activated_by", length = 255)
    private String activatedBy;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "superseded_at")
    private LocalDateTime supersededAt;

    @Column(name = "rollback_of_version")
    private Integer rollbackOfVersion;
}
