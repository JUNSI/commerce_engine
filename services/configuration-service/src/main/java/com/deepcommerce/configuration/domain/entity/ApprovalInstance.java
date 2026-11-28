package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Entity
@Table(name = "approval_instances")
@Data
@EqualsAndHashCode(callSuper = true)
public class ApprovalInstance extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "instance_no", nullable = false, unique = true, length = 32)
    private String instanceNo;

    @Column(name = "chain_code", nullable = false, length = 32)
    private String chainCode;

    @Column(name = "target_type", nullable = false, length = 32)
    private String targetType;

    @Column(name = "target_id", nullable = false, length = 64)
    private String targetId;

    @Column(nullable = false, length = 64)
    private String initiator;

    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(name = "current_step", nullable = false)
    private Integer currentStep = 0;

    @Column(name = "total_steps", nullable = false)
    private Integer totalSteps = 0;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(columnDefinition = "TEXT")
    private String reason;

    @Column(columnDefinition = "TEXT")
    private String result;

    @Column(name = "lock_key", length = 128)
    private String lockKey;

    @Column(name = "sod_checked", nullable = false)
    private Boolean sodChecked = false;
}
