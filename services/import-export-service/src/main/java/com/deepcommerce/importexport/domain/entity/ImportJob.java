package com.deepcommerce.importexport.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "`import-exports`")
@EqualsAndHashCode(callSuper = true)
public class ImportJob extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_no", nullable = false, unique = true, length = 32)
    private String jobNo;

    @Column(name = "job_name", nullable = false, length = 128)
    private String jobName;

    @Column(name = "job_type", nullable = false, length = 16)
    private String jobType;

    @Column(name = "entity_type", nullable = false, length = 32)
    private String entityType;

    @Column(name = "file_name", length = 256)
    private String fileName;

    @Column(name = "file_url", length = 512)
    private String fileUrl;

    @Column(name = "file_format", nullable = false, length = 8)
    private String fileFormat = "csv";

    @Column(name = "total_records")
    private Integer totalRecords;

    @Column(name = "success_records", nullable = false)
    private Integer successRecords = 0;

    @Column(name = "failed_records", nullable = false)
    private Integer failedRecords = 0;

    @Column(name = "error_log", columnDefinition = "TEXT")
    private String errorLog;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    @Column(name = "created_by", length = 64)
    private String createdBy;

    @Column(name = "tenant_id", length = 32)
    private String tenantId;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
