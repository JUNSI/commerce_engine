package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.config.ComplianceRule;
import com.deepcommerce.adminbff.domain.config.ComplianceRuleRepository;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ComplianceService {

    private final ComplianceRuleRepository complianceRuleRepository;

    private static final Pattern ATOMIC_PATTERN = Pattern.compile(
            "^(order\\.[a-zA-Z]+|customer\\.[a-zA-Z]+)\\s*(==|!=|>=|<=|>|<)\\s*(.+)$"
    );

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
        if (expr == null || expr.trim().isEmpty()) return Decision.PASS;
        try {
            boolean matched = evaluateExpression(expr.trim(), order);
            if (matched) {
                return "BLOCK".equals(rule.getAction()) ? Decision.BLOCK : Decision.PASS;
            }
            return Decision.PASS;
        } catch (Exception e) {
            log.warn("Failed to evaluate compliance rule '{}' expression: {}", rule.getName(), expr, e);
            return Decision.PASS; // fail-open: do not block on parse errors
        }
    }

    private boolean evaluateExpression(String expr, OrderEntity order) {
        expr = expr.trim();

        // Strip outer matching parentheses
        while (expr.startsWith("(") && expr.endsWith(")") && isBalanced(expr.substring(1, expr.length() - 1))) {
            expr = expr.substring(1, expr.length() - 1).trim();
        }

        // OR has lowest precedence
        List<String> orParts = splitByLogicalOp(expr, "OR");
        if (orParts.size() > 1) {
            return orParts.stream().anyMatch(p -> evaluateExpression(p, order));
        }

        // AND has higher precedence
        List<String> andParts = splitByLogicalOp(expr, "AND");
        if (andParts.size() > 1) {
            return andParts.stream().allMatch(p -> evaluateExpression(p, order));
        }

        return evaluateAtomic(expr, order);
    }

    private boolean isBalanced(String s) {
        int depth = 0;
        for (char c : s.toCharArray()) {
            if (c == '(') depth++;
            else if (c == ')') depth--;
            if (depth < 0) return false;
        }
        return true;
    }

    private List<String> splitByLogicalOp(String expr, String op) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipQuotedString(expr, i);
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && expr.startsWith(op, i)) {
                // Ensure it's a word boundary (not part of another word)
                int before = i - 1;
                int after = i + op.length();
                boolean beforeOk = before < 0 || !Character.isLetterOrDigit(expr.charAt(before));
                boolean afterOk = after >= expr.length() || !Character.isLetterOrDigit(expr.charAt(after));
                if (beforeOk && afterOk) {
                    parts.add(expr.substring(start, i).trim());
                    start = i + op.length();
                }
            }
        }
        if (start == 0) {
            parts.add(expr);
        } else {
            parts.add(expr.substring(start).trim());
        }
        return parts;
    }

    private int skipQuotedString(String s, int start) {
        char quote = s.charAt(start);
        for (int i = start + 1; i < s.length(); i++) {
            if (s.charAt(i) == quote) return i;
        }
        return s.length() - 1;
    }

    private boolean evaluateAtomic(String expr, OrderEntity order) {
        Matcher m = ATOMIC_PATTERN.matcher(expr);
        if (!m.matches()) {
            log.warn("Unrecognized atomic expression: {}", expr);
            return false;
        }
        String field = m.group(1);
        String op = m.group(2);
        String rawValue = m.group(3).trim();

        Object leftValue = resolveField(field, order);
        if (leftValue == null) {
            // null comparisons: only == and != are meaningful
            if ("==".equals(op)) return rawValue.equals("null") || rawValue.equals("NULL");
            if ("!=".equals(op)) return !rawValue.equals("null") && !rawValue.equals("NULL");
            return false;
        }

        // Parse right-hand side value
        Object rightValue;
        boolean isNumericComparison = leftValue instanceof BigDecimal || leftValue instanceof Number;
        if ((rawValue.startsWith("\"") && rawValue.endsWith("\"")) ||
            (rawValue.startsWith("'") && rawValue.endsWith("'"))) {
            rightValue = rawValue.substring(1, rawValue.length() - 1);
            isNumericComparison = false;
        } else if (rawValue.equals("null") || rawValue.equals("NULL")) {
            rightValue = null;
        } else if (isNumericComparison) {
            try {
                rightValue = new BigDecimal(rawValue);
            } catch (NumberFormatException e) {
                rightValue = rawValue; // fallback to string comparison
                isNumericComparison = false;
            }
        } else {
            rightValue = rawValue;
        }

        if (isNumericComparison && rightValue instanceof BigDecimal) {
            BigDecimal left = (BigDecimal) leftValue;
            BigDecimal right = (BigDecimal) rightValue;
            return switch (op) {
                case ">" -> left.compareTo(right) > 0;
                case ">=" -> left.compareTo(right) >= 0;
                case "<" -> left.compareTo(right) < 0;
                case "<=" -> left.compareTo(right) <= 0;
                case "==" -> left.compareTo(right) == 0;
                case "!=" -> left.compareTo(right) != 0;
                default -> false;
            };
        } else {
            String left = leftValue.toString();
            String right = rightValue != null ? rightValue.toString() : "null";
            return switch (op) {
                case "==" -> left.equals(right);
                case "!=" -> !left.equals(right);
                default -> false; // string comparisons with > < are not supported
            };
        }
    }

    private Object resolveField(String field, OrderEntity order) {
        return switch (field) {
            case "order.amount" -> order.getTotalAmount();
            case "order.status" -> order.getStatus();
            case "order.channel" -> order.getChannel();
            case "order.currency" -> order.getCurrency();
            case "order.riskDecision" -> order.getRiskDecision();
            case "order.orderNo" -> order.getOrderNo();
            case "order.customerId" -> order.getCustomerId();
            case "customer.tier" -> null; // not available on OrderEntity; extend if CustomerEntity is linked
            default -> null;
        };
    }

    public record ComplianceResult(Decision decision, String triggeredRule, String action) {}
}
