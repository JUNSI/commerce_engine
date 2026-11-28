package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.*;
import com.deepcommerce.configuration.domain.repository.*;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Approval Engine Service (R3-1104).
 * Supports 13+1 chains with SoD, delegation, timeout escalation, and lock semantics.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalService {

    private final ApprovalChainRepository chainRepository;
    private final ApprovalInstanceRepository instanceRepository;
    private final ApprovalStepRepository stepRepository;
    private final ConfigHistoryRepository historyRepository;

    @Transactional
    public ApprovalInstance startApproval(String chainCode, String targetType, String targetId,
                                          String initiator, String reason, Map<String, Object> context) {
        ApprovalChain chain = chainRepository.findByChainCode(chainCode)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Chain not found: " + chainCode));
        if (!Boolean.TRUE.equals(chain.getEnabled())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Chain is disabled: " + chainCode);
        }

        // SoD check: initiator cannot be the same as assignee on any step
        List<Map<String, Object>> stepsConfig = parseSteps(chain.getConfigYaml());
        boolean sodViolation = stepsConfig.stream().anyMatch(s -> initiator.equals(s.get("role")));
        if (sodViolation) {
            log.warn("SoD violation: initiator {} matches a step role in chain {}", initiator, chainCode);
            // Do not block, but flag for UI gray-out; strict mode can throw here
        }

        // Check existing pending instance for same target (operation lock)
        List<ApprovalInstance> existing = instanceRepository.findByTargetTypeAndTargetId(targetType, targetId);
        boolean hasPending = existing.stream().anyMatch(i -> "PENDING".equals(i.getStatus()) || "PAUSED".equals(i.getStatus()));
        if (hasPending) {
            throw new DcException(DcErrorCode.CONFLICT, "Pending approval already exists for target " + targetType + "/" + targetId);
        }

        ApprovalInstance instance = new ApprovalInstance();
        instance.setInstanceNo("APR" + UUID.randomUUID().toString().replace("-", "").substring(0, 13).toUpperCase());
        instance.setChainCode(chainCode);
        instance.setTargetType(targetType);
        instance.setTargetId(targetId);
        instance.setInitiator(initiator);
        instance.setStatus("PENDING");
        instance.setCurrentStep(0);
        instance.setTotalSteps(stepsConfig.size());
        instance.setReason(reason);
        instance.setLockKey(targetType + ":" + targetId);
        instance.setSodChecked(!sodViolation);
        instance.setExpiresAt(LocalDateTime.now().plusHours(72));
        ApprovalInstance saved = instanceRepository.save(instance);

        for (int i = 0; i < stepsConfig.size(); i++) {
            Map<String, Object> sc = stepsConfig.get(i);
            ApprovalStep step = new ApprovalStep();
            step.setInstanceId(saved.getId());
            step.setStepOrder(i);
            step.setRole((String) sc.getOrDefault("role", "UNKNOWN"));
            step.setAssignee((String) sc.get("assignee"));
            step.setStatus(i == 0 ? "PENDING" : "WAITING");
            step.setDueAt(LocalDateTime.now().plusHours(parseHours(sc.getOrDefault("timeoutHours", 24))));
            stepRepository.save(step);
        }

        log.info("Started approval {} for {} chain={} initiator={}", saved.getInstanceNo(), targetType, chainCode, initiator);
        return saved;
    }

    @Transactional
    public ApprovalInstance approve(String instanceNo, String actor, String comment) {
        ApprovalInstance instance = instanceRepository.findByInstanceNo(instanceNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Instance not found: " + instanceNo));
        if (!"PENDING".equals(instance.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Instance is not pending");
        }

        List<ApprovalStep> steps = stepRepository.findByInstanceIdOrderByStepOrderAsc(instance.getId());
        ApprovalStep current = steps.get(instance.getCurrentStep());

        // SoD strict check
        if (actor.equals(instance.getInitiator())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "SoD: initiator cannot approve their own request");
        }

        current.setAction("APPROVED");
        current.setStatus("APPROVED");
        current.setAssignee(actor);
        current.setComment(comment);
        current.setDecidedAt(LocalDateTime.now());
        stepRepository.save(current);

        int next = instance.getCurrentStep() + 1;
        if (next >= steps.size()) {
            instance.setStatus("APPROVED");
            instance.setCompletedAt(LocalDateTime.now());
            instance.setResult("All steps approved");
            log.info("Approval {} fully approved by {}", instanceNo, actor);
        } else {
            instance.setCurrentStep(next);
            ApprovalStep nextStep = steps.get(next);
            nextStep.setStatus("PENDING");
            stepRepository.save(nextStep);
            log.info("Approval {} advanced to step {} by {}", instanceNo, next, actor);
        }
        return instanceRepository.save(instance);
    }

    @Transactional
    public ApprovalInstance reject(String instanceNo, String actor, String comment) {
        ApprovalInstance instance = instanceRepository.findByInstanceNo(instanceNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Instance not found: " + instanceNo));
        List<ApprovalStep> steps = stepRepository.findByInstanceIdOrderByStepOrderAsc(instance.getId());
        ApprovalStep current = steps.get(instance.getCurrentStep());
        current.setAction("REJECTED");
        current.setStatus("REJECTED");
        current.setAssignee(actor);
        current.setComment(comment);
        current.setDecidedAt(LocalDateTime.now());
        stepRepository.save(current);

        instance.setStatus("REJECTED");
        instance.setCompletedAt(LocalDateTime.now());
        instance.setResult("Rejected at step " + instance.getCurrentStep() + ": " + comment);
        log.info("Approval {} rejected by {}: {}", instanceNo, actor, comment);
        return instanceRepository.save(instance);
    }

    @Transactional
    public ApprovalInstance delegate(String instanceNo, String actor, String delegatee) {
        ApprovalInstance instance = instanceRepository.findByInstanceNo(instanceNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Instance not found: " + instanceNo));
        List<ApprovalStep> steps = stepRepository.findByInstanceIdOrderByStepOrderAsc(instance.getId());
        ApprovalStep current = steps.get(instance.getCurrentStep());
        current.setDelegatee(delegatee);
        stepRepository.save(current);
        log.info("Approval {} delegated by {} to {}", instanceNo, actor, delegatee);
        return instance;
    }

    @Transactional
    public void rollbackConfig(String configKey, Long historyId, String actor) {
        ConfigHistory hist = historyRepository.findById(historyId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        if (!configKey.equals(hist.getConfigKey())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "History entry does not match config key");
        }
        ConfigHistory rollback = new ConfigHistory();
        rollback.setConfigKey(configKey);
        rollback.setConfigValue(hist.getPreviousValue());
        rollback.setScope(hist.getScope());
        rollback.setChangedBy(actor);
        rollback.setChangeType("ROLLBACK");
        rollback.setPreviousValue(hist.getConfigValue());
        historyRepository.save(rollback);
        log.info("Config {} rolled back to history {} by {}", configKey, historyId, actor);
    }

    public Page<ApprovalInstance> listByInitiator(String initiator, Pageable pageable) {
        return instanceRepository.findByInitiator(initiator, pageable);
    }

    public Page<ApprovalInstance> listByStatus(String status, Pageable pageable) {
        return instanceRepository.findByStatus(status, pageable);
    }

    public ApprovalInstance getByInstanceNo(String instanceNo) {
        return instanceRepository.findByInstanceNo(instanceNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public List<ApprovalStep> getSteps(Long instanceId) {
        return stepRepository.findByInstanceIdOrderByStepOrderAsc(instanceId);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseSteps(String yaml) {
        try {
            org.yaml.snakeyaml.Yaml y = new org.yaml.snakeyaml.Yaml();
            Map<String, Object> root = y.load(yaml);
            return (List<Map<String, Object>>) root.get("steps");
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid chain YAML");
        }
    }

    private int parseHours(Object value) {
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 24;
        }
    }
}
