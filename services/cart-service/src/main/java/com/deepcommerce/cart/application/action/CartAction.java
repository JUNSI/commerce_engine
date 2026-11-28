package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;

import java.util.Map;

public interface CartAction {
    String getActionType();
    void execute(Cart cart, Map<String, Object> payload);
}
