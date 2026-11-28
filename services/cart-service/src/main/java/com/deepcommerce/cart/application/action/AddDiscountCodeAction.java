package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class AddDiscountCodeAction implements CartAction {
    @Override
    public String getActionType() {
        return "addDiscountCode";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String code = (String) payload.get("code");
        if (code == null) return;
        // TODO(P2): integrate with promotion-service to validate and apply discount
        log.info("Discount code {} applied to cart {} (stub)", code, cart.getCartNo());
    }
}
