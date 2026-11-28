package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class SetTransactionTypeAction implements CartAction {
    @Override
    public String getActionType() {
        return "setTransactionType";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        String txType = (String) payload.get("transactionType");
        if (lineId == null || txType == null) return;
        for (CartItem item : cart.getItems()) {
            if (lineId.equals(item.getLineId())) {
                item.setTransactionType(txType);
                log.debug("Set transaction type {} on line item {} in cart {}", txType, lineId, cart.getCartNo());
                return;
            }
        }
    }
}
