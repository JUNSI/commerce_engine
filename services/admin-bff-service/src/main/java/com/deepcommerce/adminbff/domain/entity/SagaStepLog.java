package com.deepcommerce.adminbff.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "saga_step_logs")
public class SagaStepLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "saga_instance_id", nullable = false)
    private Long sagaInstanceId;

    @Column(name = "step_name", nullable = false, length = 64)
    private String stepName;

    @Column(name = "step_type", nullable = false, length = 16)
    private String stepType;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "input_data", length = 1024)
    private String inputData;

    @Column(name = "output_data", length = 1024)
    private String outputData;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "sequence", nullable = false)
    private Integer sequence;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
