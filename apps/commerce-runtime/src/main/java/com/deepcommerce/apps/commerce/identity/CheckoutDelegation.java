package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Map;
import java.util.UUID;

/** Checkout access conveyed by the verified service issuer for one buyer and cart. */
public record CheckoutDelegation(TransactionScope scope, String cartId, String channel, long buyerId, UUID quoteId) {
    static CheckoutDelegation decode(Object claim) {
        if (!(claim instanceof Map<?, ?> fields) || fields.size() != 5
                || !(fields.get("cartId") instanceof String cart) || cart.isBlank() || cart.length() > 32
                || !(fields.get("channel") instanceof String channel) || channel.isBlank() || channel.length() > 16
                || !(fields.get("buyerId") instanceof String buyer)
                || !(fields.get("quoteId") instanceof String quote)) {
            return null;
        }
        try {
            var scope = AdminActiveScope.decode(fields.get("scope")).orElse(null);
            long buyerId = Long.parseLong(buyer);
            var quoteId = UUID.fromString(quote);
            if (scope != null && buyerId > 0 && Long.toString(buyerId).equals(buyer) && quoteId.toString().equals(quote)) {
                return new CheckoutDelegation(scope, cart, channel, buyerId, quoteId);
            }
        } catch (IllegalArgumentException invalid) {
            // An invalid claim cannot grant checkout access.
        }
        return null;
    }
}
