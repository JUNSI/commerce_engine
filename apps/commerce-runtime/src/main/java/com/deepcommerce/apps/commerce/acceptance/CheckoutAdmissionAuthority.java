package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.UUID;

/** Deployment authority for a caller's delegated checkout access and trusted quote. */
public interface CheckoutAdmissionAuthority {
    /**
     * Authorize this caller's delegated buyer/cart and channel against a selling scope.
     * This check runs on every request, including replay, and does not obtain or refresh a quote.
     */
    TransactionScope authorize(Caller caller, CheckoutOrderInput input);

    record PreparedCheckout(UUID quoteId, Order draft) {}

    /** Select an existing trusted quote and prepare the non-price draft facts within the local transaction. */
    PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input);
}
