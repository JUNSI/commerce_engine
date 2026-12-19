package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class RemoveLineItemAction implements CartAction {
    private static final Logger log = LoggerFactory.getLogger(RemoveLineItemAction.class);

    @Override
    public String getActionType() {
        return "removeLineItem";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        if (lineId == null || lineId.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "lineId is required");
        }
        CartItem target = cart.getItems().stream()
            .filter(item -> lineId.equals(item.getLineId()) && "Open".equals(item.getLineStatus()))
            .findFirst().orElse(null);
        if (target == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Open cart line not found: " + lineId);
        }
        cart.getItems().remove(target);
        log.debug("Removed line item {} from cart {}", lineId, cart.getCartNo());
    }
}
