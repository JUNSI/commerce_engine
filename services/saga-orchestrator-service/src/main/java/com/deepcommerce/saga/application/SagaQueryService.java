package com.deepcommerce.saga.application;

import com.deepcommerce.saga.application.dto.SagaDryRunResponse;
import com.deepcommerce.saga.application.dto.SagaTimelineResponse;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SagaQueryService {
    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepRepository sagaStepRepository;
    private final SagaDefinitionRegistry definitionRegistry;

    public SagaInstance getSaga(Long id) {
        return sagaInstanceRepository.findById(id)
                .orElseThrow(() -> SagaApiException.notFound("Saga not found: " + id));
    }

    public List<SagaStep> getSteps(Long sagaInstanceId) {
        return sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(sagaInstanceId);
    }

    public SagaTimelineResponse buildTimeline(Long sagaInstanceId) {
        SagaInstance instance = getSaga(sagaInstanceId);
        List<SagaStep> steps = getSteps(sagaInstanceId);

        List<SagaTimelineResponse.TimelineEvent> events = new ArrayList<>();

        events.add(SagaTimelineResponse.TimelineEvent.builder()
                .timestamp(toLocalDateTime(instance.getCreatedAt()))
                .type("SAGA_STARTED")
                .description("Saga 启动: " + instance.getSagaType())
                .status(instance.getStatus())
                .build());

        for (SagaStep step : steps) {
            if (step.getStartedAt() != null) {
                events.add(SagaTimelineResponse.TimelineEvent.builder()
                        .timestamp(step.getStartedAt())
                        .type("STEP_STARTED")
                        .stepName(step.getStepName())
                        .description("开始执行: " + step.getStepName())
                        .status(step.getStatus())
                        .build());
            }
            if (step.getEndedAt() != null) {
                events.add(SagaTimelineResponse.TimelineEvent.builder()
                        .timestamp(step.getEndedAt())
                        .type("STEP_ENDED")
                        .stepName(step.getStepName())
                        .description("执行结束: " + step.getStepName() + " [" + step.getStatus() + "]")
                        .status(step.getStatus())
                        .build());
            }
        }

        if (instance.getCompletedAt() != null) {
            events.add(SagaTimelineResponse.TimelineEvent.builder()
                    .timestamp(instance.getCompletedAt())
                    .type("SAGA_COMPLETED")
                    .description("Saga 结束: " + instance.getStatus())
                    .status(instance.getStatus())
                    .build());
        }

        events.sort((a, b) -> {
            if (a.getTimestamp() == null || b.getTimestamp() == null) return 0;
            return a.getTimestamp().compareTo(b.getTimestamp());
        });

        return SagaTimelineResponse.builder()
                .sagaId(String.valueOf(instance.getId()))
                .sagaType(instance.getSagaType())
                .status(instance.getStatus())
                .events(events)
                .build();
    }

    private java.time.LocalDateTime toLocalDateTime(java.time.Instant instant) {
        if (instant == null) return null;
        return java.time.LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    public SagaDryRunResponse dryRun(String type, Map<String, Object> payload) {
        SagaDefinition def = definitionRegistry.get(type)
                .orElseThrow(() -> SagaApiException.notFound("Unknown saga type: " + type));
        return dryRun(def, type, payload);
    }

    /**
     * Dry-run an explicit definition snapshot (e.g. a DRAFT version before activation)
     * without touching the live runtime registry.
     */
    public SagaDryRunResponse dryRun(SagaDefinition def, String type, Map<String, Object> payload) {
        if (def == null) {
            throw new IllegalArgumentException("Saga definition is required for dry-run: " + type);
        }
        List<SagaDefinition.StepDef> steps = def.getSteps() == null ? List.of() : def.getSteps();
        List<SagaDryRunResponse.DryRunStep> predicted = new ArrayList<>();
        List<SagaDryRunResponse.DryRunRisk> risks = new ArrayList<>();

        for (int i = 0; i < steps.size(); i++) {
            SagaDefinition.StepDef step = steps.get(i);
            if (step == null) continue;
            predicted.add(SagaDryRunResponse.DryRunStep.builder()
                    .stepIndex(i)
                    .service(step.getService())
                    .action(step.getAction())
                    .description(step.getDescription())
                    .build());

            if (step.getCompensateAction() == null || step.getCompensateAction().isBlank()) {
                risks.add(SagaDryRunResponse.DryRunRisk.builder()
                        .step(step.getName())
                        .level("INFO")
                        .message("该步骤无补偿操作，失败将导致 Saga 进入 FAILED 状态")
                        .build());
            }
        }

        return SagaDryRunResponse.builder()
                .canProceed(true)
                .predictedSteps(predicted)
                .risks(risks)
                .build();
    }
}
