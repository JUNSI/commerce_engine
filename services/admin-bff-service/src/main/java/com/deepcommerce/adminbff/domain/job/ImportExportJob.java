package com.deepcommerce.adminbff.domain.job;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "import_export_jobs")
public class ImportExportJob {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_type", nullable = false, length = 16)
    private String jobType; // IMPORT / EXPORT

    @Column(name = "entity_type", nullable = false, length = 64)
    private String entityType; // PRODUCT / STORE / CUSTOMER / REFERENTIAL

    @Column(nullable = false, length = 256)
    private String name;

    @Column(nullable = false, length = 32)
    private String status; // PENDING / RUNNING / COMPLETED / FAILED

    @Column(name = "total_records")
    private Integer totalRecords;

    @Column(name = "success_records")
    private Integer successRecords;

    @Column(name = "fail_records")
    private Integer failRecords;

    @Column(name = "error_log", length = 4000)
    private String errorLog;

    @Column(name = "file_url", length = 512)
    private String fileUrl;

    @Column(name = "created_by", length = 64)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
