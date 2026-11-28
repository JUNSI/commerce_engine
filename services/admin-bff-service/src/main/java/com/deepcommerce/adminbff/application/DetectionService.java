package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Slf4j
@Service
public class DetectionService {

    public enum Decision { PASS, REVIEW, REJECT }

    public DetectionResult evaluate(OrderEntity order) {
        if (order == null || order.getTotalAmount() == null) {
            return new DetectionResult(Decision.PASS, "No data");
        }

        BigDecimal amount = order.getTotalAmount();
        String reason = null;
        Decision decision = Decision.PASS;

        // Rule: High value orders → REVIEW
        if (amount.compareTo(new BigDecimal("50000")) > 0) {
            decision = Decision.REVIEW;
            reason = "High value order exceeds 50,000";
        }

        // Rule: Very high value → REJECT
        if (amount.compareTo(new BigDecimal("100000")) > 0) {
            decision = Decision.REJECT;
            reason = "Order amount exceeds 100,000 limit";
        }

        // Rule: Suspicious amount pattern (e.g., exactly 99999)
        if (amount.compareTo(new BigDecimal("99999")) == 0 || amount.compareTo(new BigDecimal("99999.00")) == 0) {
            decision = Decision.REJECT;
            reason = "Suspicious amount pattern detected";
        }

        log.info("Detection evaluated order {} amount={} decision={} reason={}",
                order.getOrderNo(), amount, decision, reason);
        return new DetectionResult(decision, reason);
    }

    public record DetectionResult(Decision decision, String reason) {}
}
