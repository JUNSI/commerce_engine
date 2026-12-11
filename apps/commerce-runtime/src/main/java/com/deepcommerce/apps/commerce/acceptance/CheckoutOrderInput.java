package com.deepcommerce.apps.commerce.acceptance;

import java.util.List;

/**
 * Input model for checkout order creation.
 */
public record CheckoutOrderInput(
    String channel,
    String storeCode,
    String currency,
    String customerId,
    List<CheckoutOrderInput.LineItem> items
) {
    public record LineItem(
        String sku,
        int quantity,
        java.math.BigDecimal price
    ) {}
}
