package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.config.ComplianceRule;
import com.deepcommerce.adminbff.domain.config.ComplianceRuleRepository;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ComplianceService {

    private final ComplianceRuleRepository complianceRuleRepository;

    public enum Decision { PASS, BLOCK }

    public ComplianceResult check(OrderEntity order) {
        List<ComplianceRule> activeRules = complianceRuleRepository.findAll().stream()
                .filter(ComplianceRule::isActive)
                .toList();

        for (ComplianceRule rule : activeRules) {
            Decision decision = evaluateRule(rule, order);
            if (decision == Decision.BLOCK) {
                log.warn("Compliance BLOCK by rule {} for order {}", rule.getName(), order.getOrderNo());
                return new ComplianceResult(Decision.BLOCK, rule.getName(), rule.getAction());
            }
            if ("REVIEW".equals(rule.getAction())) {
                log.info("Compliance REVIEW triggered by rule {} for order {}", rule.getName(), order.getOrderNo());
                return new ComplianceResult(Decision.PASS, rule.getName(), "REVIEW");
            }
        }

        return new ComplianceResult(Decision.PASS, null, null);
    }

    private Decision evaluateRule(ComplianceRule rule, OrderEntity order) {
        String expr = rule.getConditionExpr();
        // Simple stub evaluation: check for known patterns
        if (expr != null && expr.contains("order.amount > 50000")) {
            if (order.getTotalAmount() != null && order.getTotalAmount().compareTo(new BigDecimal("50000")) > 0) {
                return "BLOCK".equals(rule.getAction()) ? Decision.BLOCK : Decision.PASS;
            }
        }
        return Decision.PASS;
    }

    public record ComplianceResult(Decision decision, String triggeredRule, String action) {}
}
