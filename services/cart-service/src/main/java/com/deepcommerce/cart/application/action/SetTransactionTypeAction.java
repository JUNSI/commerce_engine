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
public class SetTransactionTypeAction implements CartAction {
    private static final Logger log = LoggerFactory.getLogger(SetTransactionTypeAction.class);

    @Override
    public String getActionType() {
        return "setTransactionType";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String lineId = (String) payload.get("lineId");
        String txType = (String) payload.get("transactionType");
        if (lineId == null || txType == null || txType.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "lineId and transactionType are required");
        }
        for (CartItem item : cart.getItems()) {
            if (lineId.equals(item.getLineId()) && "Open".equals(item.getLineStatus())) {
                item.setTransactionType(txType);
                log.debug("Set transaction type {} on line item {} in cart {}", txType, lineId, cart.getCartNo());
                return;
            }
        }
        throw new DcException(DcErrorCode.NOT_FOUND, "Open cart line not found: " + lineId);
    }
}
