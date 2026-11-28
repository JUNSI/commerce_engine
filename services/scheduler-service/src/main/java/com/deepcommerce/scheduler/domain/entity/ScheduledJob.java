package com.deepcommerce.scheduler.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "scheduled_jobs", indexes = {
        @Index(name = "idx_job_status_next", columnList = "status,next_run_at"),
        @Index(name = "idx_job_type", columnList = "job_type")
})
@EqualsAndHashCode(callSuper = true)
public class ScheduledJob extends AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_name", nullable = false, length = 128)
    private String jobName;

    /** Business type: ORDER_TIMEOUT, INVENTORY_RELEASE, PAYMENT_CANCEL, etc. */
    @Column(name = "job_type", nullable = false, length = 64)
    private String jobType;

    /** PENDING, RUNNING, COMPLETED, FAILED, CANCELLED */
    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    /** Cron expression; null means one-shot task. */
    @Column(name = "cron_expression", length = 64)
    private String cronExpression;

    @Column(name = "next_run_at")
    private LocalDateTime nextRunAt;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    /** JSON payload passed to the executor. */
    @Column(name = "payload", length = 4000)
    private String payload;

    @Column(name = "retry_count")
    private Integer retryCount = 0;

    @Column(name = "max_retries")
    private Integer maxRetries = 3;

    @Column(name = "result_message", length = 2048)
    private String resultMessage;

    /** Optimistic lock for multi-instance safety. */
    @Column(name = "locked_by", length = 64)
    private String lockedBy;

    @Column(name = "locked_at")
    private LocalDateTime lockedAt;
}
