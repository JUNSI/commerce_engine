package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class SetShippingAddressAction implements CartAction {
    @Override
    public String getActionType() {
        return "setShippingAddress";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String address = (String) payload.get("address");
        if (address != null) {
            cart.setShippingAddress(address);
            log.debug("Set shipping address for cart {}", cart.getCartNo());
        }
        String store = (String) payload.get("store");
        if (store != null) {
            cart.setStore(store);
        }
    }
}
