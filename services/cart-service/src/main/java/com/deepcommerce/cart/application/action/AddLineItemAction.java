package com.deepcommerce.cart.application.action;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class AddLineItemAction implements CartAction {
    @Override
    public String getActionType() {
        return "addLineItem";
    }

    @Override
    public void execute(Cart cart, Map<String, Object> payload) {
        String skuId = (String) payload.get("skuId");
        Integer qty = (Integer) payload.get("qty");
        if (skuId == null || qty == null || qty <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid line item: skuId and positive qty required");
        }
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setLineId("LI" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        item.setSkuId(skuId);
        item.setQty(qty);
        item.setTransactionType((String) payload.getOrDefault("transactionType", "Standard"));
        item.setLineStatus("Open");
        item.setNdsk(Boolean.FALSE);
        item.setNstk(Boolean.FALSE);
        Object priceObj = payload.get("unitPriceAmount");
        if (priceObj != null) {
            item.setUnitPriceAmount(priceObj.toString());
        }
        Object currencyObj = payload.get("unitPriceCurrency");
        if (currencyObj != null) {
            item.setUnitPriceCurrency(currencyObj.toString());
        }
        cart.getItems().add(item);
        log.debug("Added line item {} to cart {}", item.getLineId(), cart.getCartNo());
    }
}
