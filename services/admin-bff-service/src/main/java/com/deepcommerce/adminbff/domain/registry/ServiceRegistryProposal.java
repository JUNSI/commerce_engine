package com.deepcommerce.adminbff.domain.registry;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "service_registry_proposals", indexes = {
    @Index(name = "idx_registry_proposal_status", columnList = "status"),
    @Index(name = "idx_registry_proposal_created", columnList = "created_at")
})
public class ServiceRegistryProposal {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Lob
    @Column(name = "yaml_content", nullable = false)
    private String yamlContent;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "base_hash", length = 64)
    private String baseHash;

    @Column(name = "change_reason", nullable = false, length = 512)
    private String reason;

    @Column(name = "created_by", nullable = false, length = 128)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "reviewed_by", length = 128)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_comment", length = 1024)
    private String reviewComment;

    @Column(name = "published_by", length = 128)
    private String publishedBy;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "backup_file", length = 256)
    private String backupFile;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (status == null) status = "PENDING_APPROVAL";
    }
}
