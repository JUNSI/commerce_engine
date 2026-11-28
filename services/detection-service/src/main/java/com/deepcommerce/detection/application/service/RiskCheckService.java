package com.deepcommerce.detection.application.service;

import com.deepcommerce.detection.domain.entity.*;
import com.deepcommerce.detection.domain.repository.*;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RiskCheckService {
    private final RiskCheckRepository riskCheckRepository;
    private final DetectionRuleRepository detectionRuleRepository;
    private final DeviceFingerprintRepository deviceFingerprintRepository;
    private final WhitelistEntryRepository whitelistRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public RiskCheck findById(Long id) {
        return riskCheckRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Risk check not found: " + id));
    }

    @Transactional
    public RiskCheck evaluate(Map<String, Object> request) {
        String orderId = (String) request.get("orderId");
        String customerId = (String) request.get("customerId");
        String channel = (String) request.get("channel");
        Number amount = (Number) request.get("amount");
        String deviceFingerprint = (String) request.get("deviceFingerprint");
        String ipAddress = (String) request.get("ipAddress");

        int riskScore = 0;
        String decision = "PASS";
        String deviceTrustLevel = "neutral";
        List<Map<String, Object>> triggeredRules = new ArrayList<>();

        List<WhitelistEntry> whitelists = whitelistRepository.findAll();
        boolean whitelisted = whitelists.stream().anyMatch(w -> matchWhitelist(w, customerId, deviceFingerprint, ipAddress));
        if (whitelisted) {
            decision = "PASS";
            riskScore = 0;
            deviceTrustLevel = "trusted";
        } else {
            List<DetectionRule> activeRules = detectionRuleRepository.findByActiveOrderByPriorityAsc(true);
            for (DetectionRule rule : activeRules) {
                Optional<Integer> score = evaluateDetectionRule(rule, amount, channel, deviceFingerprint, ipAddress);
                if (score.isPresent()) {
                    riskScore += score.get();
                    triggeredRules.add(Map.of("ruleId", String.valueOf(rule.getId()),
                            "ruleName", rule.getName(), "score", score.get()));
                }
            }

            if (deviceFingerprint != null) {
                Optional<DeviceFingerprint> fp = deviceFingerprintRepository.findByFingerprint(deviceFingerprint);
                deviceTrustLevel = fp.map(DeviceFingerprint::getTrustLevel).orElse("neutral");
                if ("suspicious".equals(deviceTrustLevel)) riskScore += 20;
                if ("blocked".equals(deviceTrustLevel)) riskScore += 100;
            }

            // Threshold band: REVIEW at 40, REJECT at 75 (R2-1127)
            if (riskScore >= 75) decision = "REJECT";
            else if (riskScore >= 40) decision = "REVIEW";
        }

        RiskCheck check = new RiskCheck();
        check.setCheckNo("DET" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        check.setOrderId(orderId);
        check.setCustomerId(customerId);
        check.setRiskScore(Math.min(riskScore, 100));
        check.setDecision(decision);
        check.setDeviceTrustLevel(deviceTrustLevel);
        check.setChannel(channel);
        try {
            check.setTriggeredRulesJson(objectMapper.writeValueAsString(triggeredRules));
        } catch (JsonProcessingException e) {
            check.setTriggeredRulesJson("[]");
        }
        check = riskCheckRepository.save(check);

        // Emit detection.risk.evaluated event via Outbox
        emitRiskEvaluatedEvent(check, triggeredRules);
        return check;
    }

    private void emitRiskEvaluatedEvent(RiskCheck check, List<Map<String, Object>> triggeredRules) {
        try {
            Map<String, Object> payload = Map.of(
                    "checkNo", check.getCheckNo(),
                    "orderId", check.getOrderId(),
                    "customerId", check.getCustomerId(),
                    "decision", check.getDecision(),
                    "riskScore", check.getRiskScore(),
                    "deviceTrustLevel", check.getDeviceTrustLevel(),
                    "triggeredRules", triggeredRules,
                    "evaluatedAt", LocalDateTime.now().toString()
            );
            OutboxEvent event = new OutboxEvent();
            event.setAggregateType("detection");
            event.setAggregateId(check.getCheckNo());
            event.setEventType("detection.risk.evaluated.v1");
            event.setPayload(objectMapper.writeValueAsString(payload));
            event.setDestination("detection.events");
            outboxRepository.save(event);
        } catch (Exception e) {
            log.error("Failed to emit detection.risk.evaluated event for checkNo={}", check.getCheckNo(), e);
        }
    }

    private Optional<Integer> evaluateDetectionRule(DetectionRule rule, Number amount, String channel,
                                                     String deviceFingerprint, String ipAddress) {
        String condition = rule.getConditionExpr();
        if (condition == null) return Optional.empty();
        if (condition.contains("amount>") && amount != null) {
            int threshold = extractThreshold(condition);
            if (amount.doubleValue() > threshold) {
                return Optional.of(rule.getScore() != null ? rule.getScore() : 10);
            }
        }
        if (condition.contains("new_device") && deviceFingerprint == null) {
            return Optional.of(rule.getScore() != null ? rule.getScore() : 15);
        }
        if (condition.contains("high_risk_ip") && ipAddress != null) {
            return Optional.of(rule.getScore() != null ? rule.getScore() : 25);
        }
        return Optional.empty();
    }

    private int extractThreshold(String condition) {
        try {
            String num = condition.replaceAll(".*>(\\d+).*", "$1");
            return Integer.parseInt(num);
        } catch (Exception e) {
            return 10000;
        }
    }

    private boolean matchWhitelist(WhitelistEntry entry, String customerId, String deviceFingerprint, String ipAddress) {
        return switch (entry.getType()) {
            case "customer" -> customerId != null && customerId.equals(entry.getValue());
            case "device" -> deviceFingerprint != null && deviceFingerprint.equals(entry.getValue());
            case "ip" -> ipAddress != null && ipAddress.equals(entry.getValue());
            default -> false;
        };
    }

    @Transactional
    public DetectionRule createRule(String name, String condition, String action, Integer score, Integer priority, Boolean active) {
        DetectionRule rule = new DetectionRule();
        rule.setName(name);
        rule.setConditionExpr(condition);
        rule.setAction(action);
        rule.setScore(score);
        rule.setPriority(priority != null ? priority : 100);
        rule.setActive(active != null ? active : true);
        return detectionRuleRepository.save(rule);
    }

    public List<DetectionRule> listRules(Boolean active) {
        if (active != null) {
            return detectionRuleRepository.findByActiveOrderByPriorityAsc(active);
        }
        return detectionRuleRepository.findAll();
    }

    @Transactional
    public DetectionRule updateRule(Long id, Map<String, Object> updates) {
        DetectionRule rule = detectionRuleRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        if (updates.containsKey("condition")) {
            rule.setConditionExpr((String) updates.get("condition"));
        }
        if (updates.containsKey("action")) {
            rule.setAction((String) updates.get("action"));
        }
        if (updates.containsKey("score")) {
            rule.setScore((Integer) updates.get("score"));
        }
        if (updates.containsKey("active")) {
            rule.setActive((Boolean) updates.get("active"));
        }
        return detectionRuleRepository.save(rule);
    }

    @Transactional
    public void deleteRule(Long id) {
        detectionRuleRepository.deleteById(id);
    }

    @Transactional
    public DeviceFingerprint registerFingerprint(String fingerprint, String userAgent, String screenResolution) {
        Optional<DeviceFingerprint> existing = deviceFingerprintRepository.findByFingerprint(fingerprint);
        if (existing.isPresent()) {
            DeviceFingerprint fp = existing.get();
            fp.setUserAgent(userAgent);
            fp.setScreenResolution(screenResolution);
            return deviceFingerprintRepository.save(fp);
        }
        DeviceFingerprint fp = new DeviceFingerprint();
        fp.setFingerprint(fingerprint);
        fp.setUserAgent(userAgent);
        fp.setScreenResolution(screenResolution);
        fp.setTrustLevel("neutral");
        return deviceFingerprintRepository.save(fp);
    }

    @Transactional
    public WhitelistEntry addWhitelist(String type, String value, String reason) {
        WhitelistEntry entry = new WhitelistEntry();
        entry.setType(type);
        entry.setValue(value);
        entry.setReason(reason);
        return whitelistRepository.save(entry);
    }
}
