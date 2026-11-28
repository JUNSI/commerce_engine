package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class SetLineItemCustomFieldAction implements CartAction {
    @Override
    public String getActionType() {
        return "setLineItemCustomField";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        String name = (String) payload.get("name");
        Object value = payload.get("value");
        if (lineId == null || name == null) return;
        for (CartItem item : cart.getItems()) {
            if (lineId.equals(item.getLineId())) {
                // Custom fields stored as JSON in metadata column (future enhancement)
                log.debug("Set custom field {}={} on line item {} in cart {}", name, value, lineId, cart.getCartNo());
                return;
            }
        }
    }
}
