package com.deepcommerce.saga.application;

import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SagaEngine {
    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepRepository sagaStepRepository;
    private final SagaStepExecutor stepExecutor;
    private final SagaCompensator compensator;
    private final SagaDefinitionRegistry definitionRegistry;
    private final SagaDryRunContracts dryRunContracts;
    private final ObjectMapper objectMapper;

    @Transactional
    public SagaInstance startSaga(SagaStartRequest request) {
        String sagaType = request.getType();
        var definition = request.isDryRun()
                ? dryRunContracts.find(sagaType).or(() -> definitionRegistry.get(sagaType))
                : definitionRegistry.get(sagaType);
        SagaDefinition def = definition
                .orElseThrow(() -> new IllegalArgumentException("Unknown saga type: " + sagaType));

        String sagaKey = sagaType + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        List<SagaStep> steps = def.buildSteps(request.getPayload());

        SagaInstance instance = new SagaInstance();
        instance.setSagaType(sagaType);
        instance.setSagaKey(sagaKey);
        instance.setStatus(SagaStatus.PENDING.name());
        instance.setCurrentStep(0);
        instance.setTotalSteps(steps.size());
        instance.setDryRun(request.isDryRun());
        try {
            instance.setPayload(objectMapper.writeValueAsString(request.getPayload()));
        } catch (Exception e) {
            instance.setPayload("{}");
        }
        instance = sagaInstanceRepository.save(instance);

        for (SagaStep step : steps) {
            step.setSagaInstanceId(instance.getId());
            sagaStepRepository.save(step);
        }

        if (Boolean.TRUE.equals(instance.getDryRun())) {
            instance.setStatus(SagaStatus.COMPLETED.name());
            instance.setCompletedAt(LocalDateTime.now());
            log.info("Saga {} dry-run completed", sagaKey);
            return sagaInstanceRepository.save(instance);
        }

        instance.setStatus(SagaStatus.IN_PROGRESS.name());
        sagaInstanceRepository.save(instance);
        log.info("Saga {} started with {} steps", sagaKey, steps.size());

        try {
            stepExecutor.executeNextStep(instance);
            if (instance.getCurrentStep() >= steps.size()) {
                instance.setStatus(SagaStatus.COMPLETED.name());
                instance.setCompletedAt(LocalDateTime.now());
            }
            sagaInstanceRepository.save(instance);
        } catch (Exception e) {
            sagaInstanceRepository.save(instance);
            throw e;
        }
        return instance;
    }

    @Transactional
    public void compensateSaga(Long sagaInstanceId, String reason, Integer stepIndex) {
        SagaInstance instance = sagaInstanceRepository.findById(sagaInstanceId)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaInstanceId));
        compensator.compensate(instance, stepIndex);
        sagaInstanceRepository.save(instance);
    }

    @Transactional
    public void continueSaga(Long sagaInstanceId) {
        SagaInstance instance = sagaInstanceRepository.findById(sagaInstanceId)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaInstanceId));
        if (!SagaStatus.IN_PROGRESS.name().equals(instance.getStatus())) {
            log.warn("Saga {} is not in progress, status={}", instance.getSagaKey(), instance.getStatus());
            return;
        }
        try {
            // Mark the current async step as completed and advance
            List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
            int currentIndex = instance.getCurrentStep() == null ? 0 : instance.getCurrentStep();
            if (currentIndex < steps.size()) {
                SagaStep currentStep = steps.get(currentIndex);
                currentStep.setStatus("SUCCESS");
                currentStep.setEndedAt(LocalDateTime.now());
                sagaStepRepository.save(currentStep);
                instance.setCurrentStep(currentIndex + 1);
                sagaInstanceRepository.save(instance);
                log.info("Saga {} async step {} marked complete, advancing to step {}",
                        instance.getSagaKey(), currentStep.getStepName(), instance.getCurrentStep());
            }
            stepExecutor.executeNextStep(instance);
            if (instance.getCurrentStep() >= instance.getTotalSteps()) {
                instance.setStatus(SagaStatus.COMPLETED.name());
                instance.setCompletedAt(LocalDateTime.now());
            }
            sagaInstanceRepository.save(instance);
        } catch (Exception e) {
            compensator.compensate(instance, null);
            sagaInstanceRepository.save(instance);
        }
    }

    @Transactional
    public void pauseSaga(Long sagaInstanceId) {
        SagaInstance instance = sagaInstanceRepository.findById(sagaInstanceId)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaInstanceId));
        if (!SagaStatus.IN_PROGRESS.name().equals(instance.getStatus())) {
            throw new IllegalStateException("Saga is not in progress");
        }
        instance.setStatus(SagaStatus.PAUSED.name());
        sagaInstanceRepository.save(instance);
        log.info("Saga {} paused", instance.getSagaKey());
    }

    @Transactional
    public void resumeSaga(Long sagaInstanceId) {
        SagaInstance instance = sagaInstanceRepository.findById(sagaInstanceId)
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaInstanceId));
        if (!SagaStatus.PAUSED.name().equals(instance.getStatus())) {
            throw new IllegalStateException("Saga is not paused");
        }
        instance.setStatus(SagaStatus.IN_PROGRESS.name());
        sagaInstanceRepository.save(instance);
        log.info("Saga {} resumed", instance.getSagaKey());
    }

    public boolean tryLock(Long sagaInstanceId, String workerId) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lockExpiresAt = now.plusMinutes(5);
        int rows = sagaInstanceRepository.tryLock(sagaInstanceId, workerId, now, lockExpiresAt, now);
        return rows > 0;
    }

    public void unlock(Long sagaInstanceId, String workerId) {
        sagaInstanceRepository.unlock(sagaInstanceId, workerId);
    }
}
