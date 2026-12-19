package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SetBillingAddressAction implements CartAction {
    @Override
    public String getActionType() {
        return "setBillingAddress";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String address = (String) payload.get("address");
        if (address == null || address.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Billing address is required");
        }
        cart.setBillingAddress(address);
    }
}
