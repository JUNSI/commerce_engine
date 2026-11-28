package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class ChangeLineItemQuantityAction implements CartAction {
    @Override
    public String getActionType() {
        return "changeLineItemQuantity";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        Integer qty = (Integer) payload.get("qty");
        if (lineId == null || qty == null || qty < 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid quantity change request");
        }
        for (CartItem item : cart.getItems()) {
            if (lineId.equals(item.getLineId())) {
                if (qty == 0) {
                    cart.getItems().remove(item);
                    log.debug("Removed line item {} (qty set to 0) from cart {}", lineId, cart.getCartNo());
                } else {
                    item.setQty(qty);
                    log.debug("Changed line item {} qty to {} in cart {}", lineId, qty, cart.getCartNo());
                }
                return;
            }
        }
        log.warn("Line item {} not found in cart {}", lineId, cart.getCartNo());
    }
}
