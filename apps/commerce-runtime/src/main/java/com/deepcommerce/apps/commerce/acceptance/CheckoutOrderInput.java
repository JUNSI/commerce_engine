package com.deepcommerce.apps.commerce.acceptance;

import java.math.BigDecimal;
import java.util.List;

/**
 * Input model for checkout order creation.
 */
public record CheckoutOrderInput(
    String channel,
    String storeCode,
    String currency,
    String customerId,
    List<CheckoutOrderInput.LineItem> items,
    String quoteId
) {
    public CheckoutOrderInput(String channel, String storeCode, String currency, String customerId,
                              List<CheckoutOrderInput.LineItem> items) {
        this(channel, storeCode, currency, customerId, items, null);
    }

    public record LineItem(
        String sku,
        int quantity,
        BigDecimal price
    ) {}
}
