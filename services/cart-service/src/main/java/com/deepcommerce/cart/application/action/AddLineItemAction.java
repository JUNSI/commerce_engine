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
        Object qtyObj = payload.get("qty");
        Integer qty = qtyObj instanceof Number ? ((Number) qtyObj).intValue() : null;
        if (skuId == null || qty == null || qty <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid line item: skuId and positive qty required");
        }
        CartItem item = new CartItem();
        item.setCart(cart);
        item.setLineId("LI" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        item.setSkuId(skuId);
        item.setQty(qty);
        String transactionType = (String) payload.getOrDefault("transactionType", "Standard");
        String lineServices = (String) payload.get("lineServices");
        item.setTransactionType(lineServices != null && !lineServices.isBlank() ? lineServices : transactionType);
        item.setLineStatus("Open");
        if (lineServices != null && !lineServices.isBlank()) {
            item.setVasServices("{\"lineServices\":\"" + lineServices.replace("\"", "").replace("\\", "") + "\"}");
        }
        Object priceBreakdown = payload.get("priceBreakdown");
        if (priceBreakdown != null) {
            item.setPriceBreakdown(priceBreakdown.toString());
        }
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
        if (item.getUnitPriceAmount() != null) {
            try {
                java.math.BigDecimal amount = new java.math.BigDecimal(item.getUnitPriceAmount());
                if (amount.signum() < 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Unit price cannot be negative");
                }
                item.setUnitPriceAmount(amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            } catch (NumberFormatException e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid unit price");
            }
        }
        cart.getItems().add(item);
        log.debug("Added line item {} to cart {}", item.getLineId(), cart.getCartNo());
    }
}
