package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class SetShippingMethodAction implements CartAction {
    @Override
    public String getActionType() {
        return "setShippingMethod";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String method = (String) payload.get("shippingMethod");
        if (method != null) {
            // TODO(P2): calculate shipping fee based on method
            log.info("Shipping method {} set for cart {} (stub)", method, cart.getCartNo());
        }
    }
}
