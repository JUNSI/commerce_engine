package com.deepcommerce.cart.application.action;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class CartActionRegistry {
    private final List<CartAction> actions;
    private final Map<String, CartAction> registry = new HashMap<>();

    public CartActionRegistry(List<CartAction> actions) {
        this.actions = actions;
    }

    @PostConstruct
    public void init() {
        for (CartAction action : actions) {
            registry.put(action.getActionType(), action);
        }
    }

    public CartAction get(String actionType) {
        return registry.get(actionType);
    }

    public boolean supports(String actionType) {
        return registry.containsKey(actionType);
    }
}
