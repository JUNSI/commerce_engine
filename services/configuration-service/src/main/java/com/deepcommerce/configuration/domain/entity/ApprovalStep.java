package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Entity
@Table(name = "approval_steps")
@Data
@EqualsAndHashCode(callSuper = true)
public class ApprovalStep extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "instance_id", nullable = false)
    private Long instanceId;

    @Column(name = "step_order", nullable = false)
    private Integer stepOrder;

    @Column(nullable = false, length = 32)
    private String role;

    @Column(length = 64)
    private String assignee;

    @Column(length = 64)
    private String delegatee;

    @Column(length = 16)
    private String action;

    @Column(nullable = false, length = 16)
    private String status = "PENDING";

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "due_at")
    private LocalDateTime dueAt;
}
