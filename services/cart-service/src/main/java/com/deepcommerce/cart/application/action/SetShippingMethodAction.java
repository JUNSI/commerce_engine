package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SetShippingMethodAction implements CartAction {
    @Override
    public String getActionType() {
        return "setShippingMethod";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        throw new DcException(DcErrorCode.INVALID_REQUEST,
            "Shipping fee calculation is not integrated; shipping method was not applied");
    }
}
