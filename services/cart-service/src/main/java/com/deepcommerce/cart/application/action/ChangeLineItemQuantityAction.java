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
public class ChangeLineItemQuantityAction implements CartAction {
    private static final Logger log = LoggerFactory.getLogger(ChangeLineItemQuantityAction.class);

    @Override
    public String getActionType() {
        return "changeLineItemQuantity";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        Object qtyObj = payload.get("qty");
        Integer qty = qtyObj instanceof Number ? ((Number) qtyObj).intValue() : null;
        if (lineId == null || lineId.isBlank() || qty == null || qty < 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid quantity change request");
        }
        Object versionObj = payload.get("version");
        CartItem found = null;
        for (CartItem item : cart.getItems()) {
            if (lineId.equals(item.getLineId())) {
                found = item;
                break;
            }
        }
        if (found == null || !"Open".equals(found.getLineStatus())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Open cart line not found: " + lineId);
        }
        if (versionObj instanceof Number && found.getVersion() != null
            && !found.getVersion().equals(((Number) versionObj).longValue())) {
            throw new DcException(DcErrorCode.CONFLICT, "Line version conflict for line: " + lineId);
        }
        if (qty == 0) {
            cart.getItems().remove(found);
            log.debug("Removed line item {} (qty set to 0) from cart {}", lineId, cart.getCartNo());
        } else {
            found.setQty(qty);
            log.debug("Changed line item {} qty to {} in cart {}", lineId, qty, cart.getCartNo());
        }
    }
}
