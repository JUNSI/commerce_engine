package com.deepcommerce.adminbff.domain.order;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
public class OrderStateMachine {

    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "DRAFT", Set.of("CONFIRMED", "CANCELLED"),
            "CONFIRMED", Set.of("PENDING_PAYMENT", "CANCELLED"),
            "PENDING_PAYMENT", Set.of("PAID", "CANCELLED"),
            "PAID", Set.of("SHIPPED", "CANCELLED"),
            "SHIPPED", Set.of("DELIVERED"),
            "DELIVERED", Set.of("RETURNED"),
            "RISK_REVIEW", Set.of("CONFIRMED", "CANCELLED"),
            "CANCELLED", Set.of()
    );

    public boolean canTransition(String fromStatus, String toStatus) {
        if (fromStatus == null || toStatus == null) return false;
        if (fromStatus.equals(toStatus)) return true;
        Set<String> allowed = TRANSITIONS.get(fromStatus);
        return allowed != null && allowed.contains(toStatus);
    }

    public String getAllowedTransitions(String status) {
        Set<String> allowed = TRANSITIONS.getOrDefault(status, Set.of());
        return String.join(", ", allowed);
    }
}
