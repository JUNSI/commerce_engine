package com.deepcommerce.saga.domain;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "saga_instances")
@EqualsAndHashCode(callSuper = true)
public class SagaInstance extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "saga_type", nullable = false)
    private String sagaType;

    @Column(name = "saga_key", nullable = false, unique = true)
    private String sagaKey;

    @Column(nullable = false)
    private String status;

    @Column(name = "current_step")
    private Integer currentStep = 0;

    @Column(name = "total_steps")
    private Integer totalSteps = 0;

    @Column(name = "locked_by")
    private String lockedBy;

    @Column(name = "locked_at")
    private LocalDateTime lockedAt;

    @Column(name = "lock_expires_at")
    private LocalDateTime lockExpiresAt;

    @Column(name = "payload", length = 4000)
    private String payload;

    @Column(name = "context", length = 4000)
    private String context;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "dry_run")
    private Boolean dryRun = false;
}
