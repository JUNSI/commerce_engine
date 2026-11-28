package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class RemoveLineItemAction implements CartAction {
    @Override
    public String getActionType() {
        return "removeLineItem";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        if (lineId == null) return;
        boolean removed = cart.getItems().removeIf(item -> lineId.equals(item.getLineId()));
        if (removed) {
            log.debug("Removed line item {} from cart {}", lineId, cart.getCartNo());
        }
    }
}
