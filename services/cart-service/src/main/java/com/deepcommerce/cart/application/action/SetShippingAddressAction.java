package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SetShippingAddressAction implements CartAction {
    @Override
    public String getActionType() {
        return "setShippingAddress";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String address = (String) payload.get("address");
        String store = (String) payload.get("store");
        if ((address == null || address.isBlank()) && (store == null || store.isBlank())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Shipping address or store is required");
        }
        if (address != null && !address.isBlank()) {
            cart.setShippingAddress(address);
        }
        if (store != null && !store.isBlank()) {
            cart.setStore(store);
        }
    }
}
