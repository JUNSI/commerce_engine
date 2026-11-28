package com.deepcommerce.compliance.application.service;

import com.deepcommerce.compliance.domain.entity.BlacklistEntry;
import com.deepcommerce.compliance.domain.entity.ComplianceCheck;
import com.deepcommerce.compliance.domain.entity.ComplianceRule;
import com.deepcommerce.compliance.domain.repository.BlacklistEntryRepository;
import com.deepcommerce.compliance.domain.repository.ComplianceCheckRepository;
import com.deepcommerce.compliance.domain.repository.ComplianceRuleRepository;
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
public class ComplianceCheckService {
    private final ComplianceCheckRepository checkRepository;
    private final ComplianceRuleRepository ruleRepository;
    private final BlacklistEntryRepository blacklistRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public ComplianceCheck findById(Long id) {
        return checkRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Compliance check not found: " + id));
    }

    @Transactional
    public ComplianceCheck check(Map<String, Object> request) {
        String orderId = (String) request.get("orderId");
        String customerId = (String) request.get("customerId");
        String channel = (String) request.get("channel");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        @SuppressWarnings("unchecked")
        Map<String, Object> shippingAddress = (Map<String, Object>) request.get("shippingAddress");

        List<Map<String, Object>> violations = new ArrayList<>();
        boolean passed = true;

        List<ComplianceRule> activeRules = ruleRepository.findByActive(true);
        for (ComplianceRule rule : activeRules) {
            Optional<Map<String, Object>> violation = evaluateRule(rule, customerId, items, shippingAddress);
            if (violation.isPresent()) {
                violations.add(violation.get());
                if ("block".equals(rule.getSeverity())) {
                    passed = false;
                }
            }
        }

        List<BlacklistEntry> blacklist = blacklistRepository.findByExpiryAtAfter(LocalDateTime.now());
        for (BlacklistEntry entry : blacklist) {
            if (matchBlacklist(entry, customerId, request)) {
                violations.add(Map.of(
                        "ruleCode", "BLACKLIST_" + entry.getType().toUpperCase(),
                        "severity", "block",
                        "message", "Blacklisted: " + entry.getReason()
                ));
                passed = false;
            }
        }

        String ruleId = activeRules.stream().findFirst().map(ComplianceRule::getRuleCode).orElse("DEFAULT");
        String ruleVersion = activeRules.stream().findFirst().map(r -> String.valueOf(r.getId())).orElse("1");

        ComplianceCheck check = new ComplianceCheck();
        check.setCheckNo("CMP" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        check.setOrderId(orderId);
        check.setCustomerId(customerId);
        check.setChannel(channel);
        check.setPassed(passed);
        check.setRuleId(ruleId);
        check.setRuleVersion(ruleVersion);
        try {
            check.setResultJson(objectMapper.writeValueAsString(Map.of("passed", passed, "violations", violations, "ruleId", ruleId, "ruleVersion", ruleVersion)));
        } catch (JsonProcessingException e) {
            check.setResultJson("{\"passed\":false}");
        }
        check = checkRepository.save(check);

        // Emit compliance.checked event via Outbox
        emitComplianceCheckedEvent(check, violations);
        return check;
    }

    @Transactional
    public Map<String, Object> identityCheck(String customerId, String country) {
        boolean required = "CN".equalsIgnoreCase(country);
        boolean passed = true;
        List<String> violations = new ArrayList<>();

        if (required) {
            List<BlacklistEntry> blacklist = blacklistRepository.findByExpiryAtAfter(LocalDateTime.now());
            for (BlacklistEntry entry : blacklist) {
                if ("customer".equals(entry.getType()) && customerId != null && customerId.equals(entry.getValue())) {
                    passed = false;
                    violations.add("identity.blacklisted: " + entry.getReason());
                }
            }
        }

        String ruleId = "identity_check_v1";
        Map<String, Object> result = new HashMap<>();
        result.put("required", required);
        result.put("passed", passed);
        result.put("ruleId", ruleId);
        result.put("violations", violations);
        return result;
    }

    private void emitComplianceCheckedEvent(ComplianceCheck check, List<Map<String, Object>> violations) {
        try {
            Map<String, Object> payload = Map.of(
                    "checkNo", check.getCheckNo(),
                    "orderId", check.getOrderId(),
                    "passed", check.getPassed(),
                    "ruleId", check.getRuleId(),
                    "ruleVersion", check.getRuleVersion(),
                    "violations", violations,
                    "checkedAt", LocalDateTime.now().toString()
            );
            OutboxEvent event = new OutboxEvent();
            event.setAggregateType("compliance");
            event.setAggregateId(check.getCheckNo());
            event.setEventType("compliance.checked.v1");
            event.setPayload(objectMapper.writeValueAsString(payload));
            event.setDestination("compliance.events");
            outboxRepository.save(event);
        } catch (Exception e) {
            log.error("Failed to emit compliance.checked event for checkNo={}", check.getCheckNo(), e);
        }
    }

    private Optional<Map<String, Object>> evaluateRule(ComplianceRule rule, String customerId,
                                                        List<Map<String, Object>> items,
                                                        Map<String, Object> shippingAddress) {
        String expr = rule.getExpression();
        if (expr == null || expr.isEmpty()) return Optional.empty();

        if (expr.contains("cross_region") && shippingAddress != null) {
            String region = (String) shippingAddress.get("regionCode");
            if (region != null && !region.equalsIgnoreCase("CN")) {
                return Optional.of(Map.of("ruleCode", rule.getRuleCode(), "severity", rule.getSeverity(),
                        "message", "Cross-region sale restricted"));
            }
        }
        if (expr.contains("purchase_limit") && items != null) {
            int totalQty = items.stream().mapToInt(i -> (Integer) i.getOrDefault("qty", 0)).sum();
            if (totalQty > 10) {
                return Optional.of(Map.of("ruleCode", rule.getRuleCode(), "severity", rule.getSeverity(),
                        "message", "Purchase limit exceeded"));
            }
        }
        if (expr.contains("age_restriction")) {
            return Optional.of(Map.of("ruleCode", rule.getRuleCode(), "severity", rule.getSeverity(),
                    "message", "Age restriction check required"));
        }
        return Optional.empty();
    }

    private boolean matchBlacklist(BlacklistEntry entry, String customerId, Map<String, Object> request) {
        return switch (entry.getType()) {
            case "customer" -> customerId != null && customerId.equals(entry.getValue());
            case "email" -> Objects.equals(request.get("customerEmail"), entry.getValue());
            case "phone" -> Objects.equals(request.get("customerPhone"), entry.getValue());
            case "ip" -> Objects.equals(request.get("ipAddress"), entry.getValue());
            default -> false;
        };
    }

    @Transactional
    public ComplianceRule createRule(String ruleCode, String ruleType, String expression,
                                      String severity, Boolean active) {
        ComplianceRule rule = new ComplianceRule();
        rule.setRuleCode(ruleCode);
        rule.setRuleType(ruleType);
        rule.setExpression(expression);
        rule.setSeverity(severity != null ? severity : "block");
        rule.setActive(active != null ? active : true);
        return ruleRepository.save(rule);
    }

    public List<ComplianceRule> listRules(String ruleType, Boolean active) {
        if (ruleType != null && active != null) {
            return ruleRepository.findByRuleTypeAndActive(ruleType, active);
        }
        if (active != null) {
            return ruleRepository.findByActive(active);
        }
        return ruleRepository.findAll();
    }

    @Transactional
    public ComplianceRule updateRule(Long id, Map<String, Object> updates) {
        ComplianceRule rule = ruleRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        if (updates.containsKey("expression")) {
            rule.setExpression((String) updates.get("expression"));
        }
        if (updates.containsKey("severity")) {
            rule.setSeverity((String) updates.get("severity"));
        }
        if (updates.containsKey("active")) {
            rule.setActive((Boolean) updates.get("active"));
        }
        return ruleRepository.save(rule);
    }

    @Transactional
    public void deleteRule(Long id) {
        ruleRepository.deleteById(id);
    }

    @Transactional
    public BlacklistEntry addBlacklist(String type, String value, String reason, LocalDateTime expiryAt) {
        BlacklistEntry entry = new BlacklistEntry();
        entry.setType(type);
        entry.setValue(value);
        entry.setReason(reason);
        entry.setExpiryAt(expiryAt);
        return blacklistRepository.save(entry);
    }

    public List<BlacklistEntry> listBlacklist(String type, String value) {
        if (type != null && value != null) {
            return blacklistRepository.findByTypeAndValue(type, value);
        }
        if (type != null) {
            return blacklistRepository.findByType(type);
        }
        return blacklistRepository.findAll();
    }
}
