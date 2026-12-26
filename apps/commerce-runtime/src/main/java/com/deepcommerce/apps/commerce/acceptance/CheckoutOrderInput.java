package com.deepcommerce.apps.commerce.acceptance;

import java.math.BigDecimal;
import java.util.List;

/**
 * Typed input model for checkout order creation. Client-supplied totals are validated against
 * the consumed quote but are never trusted as the source of truth.
 */
public record CheckoutOrderInput(
    String channel,
    String storeCode,
    String currency,
    String customerId,
    List<CheckoutOrderInput.LineItem> items,
    String quoteId,
    String cartId,
    String checkoutCartId,
    BigDecimal totalAmount,
    String notificationChannel,
    String notificationRecipient,
    String notificationLocale,
    String shippingAddressJson
) {
    public CheckoutOrderInput(String channel, String storeCode, String currency, String customerId,
                              List<CheckoutOrderInput.LineItem> items, String quoteId,
                              String cartId, String checkoutCartId, BigDecimal totalAmount) {
        this(channel, storeCode, currency, customerId, items, quoteId, cartId, checkoutCartId, totalAmount,
            null, null, null, null);
    }

    public CheckoutOrderInput(String channel, String storeCode, String currency, String customerId,
                              List<CheckoutOrderInput.LineItem> items, String quoteId) {
        this(channel, storeCode, currency, customerId, items, quoteId, null, null, null, null, null, null, null);
    }

    public CheckoutOrderInput(String channel, String storeCode, String currency, String customerId,
                              List<CheckoutOrderInput.LineItem> items) {
        this(channel, storeCode, currency, customerId, items, null, null, null, null, null, null, null, null);
    }

    public record LineItem(
        String sku,
        int quantity,
        BigDecimal price
    ) {}
}
