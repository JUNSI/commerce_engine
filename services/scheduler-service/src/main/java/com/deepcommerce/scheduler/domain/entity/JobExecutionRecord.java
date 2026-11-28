package com.deepcommerce.scheduler.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Execution record for scheduled jobs.
 * UK (biz_date, job_id) ensures one execution per business day per job.
 */
@Data
@Entity
@Table(name = "job_execution_records", indexes = {
        @Index(name = "idx_jer_job_id", columnList = "job_id"),
        @Index(name = "idx_jer_status", columnList = "status"),
        @Index(name = "idx_jer_started_at", columnList = "started_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_jer_bizdate_job", columnNames = {"biz_date", "job_id"})
})
@EqualsAndHashCode(callSuper = true)
public class JobExecutionRecord extends AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Business date (date dimension for idempotency). */
    @Column(name = "biz_date", nullable = false)
    private LocalDate bizDate;

    /** Reference to scheduled_jobs.id. */
    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "job_name", nullable = false, length = 128)
    private String jobName;

    @Column(name = "job_type", nullable = false, length = 64)
    private String jobType;

    /** PENDING, RUNNING, COMPLETED, FAILED, SKIPPED */
    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "worker_id", length = 64)
    private String workerId;

    /** Who triggered manually; null = scheduler. */
    @Column(name = "triggered_by", length = 64)
    private String triggeredBy;

    @Column(name = "result_message", length = 2048)
    private String resultMessage;

    @Column(name = "retry_count")
    private Integer retryCount = 0;

    @Column(name = "max_retries")
    private Integer maxRetries = 3;

    /** Number of items processed (for batch jobs). */
    @Column(name = "processed_count")
    private Integer processedCount = 0;

    /** Number of items failed (for batch jobs). */
    @Column(name = "failed_count")
    private Integer failedCount = 0;
}
