package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class SetBillingAddressAction implements CartAction {
    @Override
    public String getActionType() {
        return "setBillingAddress";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String address = (String) payload.get("address");
        if (address != null) {
            cart.setBillingAddress(address);
            log.debug("Set billing address for cart {}", cart.getCartNo());
        }
    }
}
