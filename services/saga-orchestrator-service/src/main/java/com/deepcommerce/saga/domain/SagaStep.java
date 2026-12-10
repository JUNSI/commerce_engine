package com.deepcommerce.saga.domain;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "saga_steps")
@EqualsAndHashCode(callSuper = true)
public class SagaStep extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "saga_instance_id", nullable = false)
    private Long sagaInstanceId;

    @Column(name = "step_name", nullable = false)
    private String stepName;

    @Column(name = "step_index", nullable = false)
    private Integer stepOrder;

    @Column(name = "service_name")
    private String serviceName;

    @Column(name = "action_type")
    private String actionType;

    @Column(name = "compensate_action")
    private String compensateAction;

    @Column(name = "status")
    private String status;

    @Column(name = "compensated")
    private Boolean compensated = false;

    @Column(name = "error_message", length = 2000)
    private String errorMsg;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime endedAt;

    @Column(name = "async_step")
    private Boolean async;

    @Column(name = "step_timeout", length = 16)
    private String stepTimeout;

    @Column(name = "max_retry")
    private Integer maxRetry = 0;

    @Column(name = "wait_condition", length = 64)
    private String waitCondition;

    @Column(name = "on_result_mapping", length = 512)
    private String onResultMapping;

    @Column(name = "timeout_action", length = 32)
    private String timeoutAction;

    @Column(name = "input_schema", length = 256)
    private String inputSchema;

    @Column(name = "output_schema", length = 256)
    private String outputSchema;

    @Column(name = "fallback_action", length = 512)
    private String fallbackAction;
}
