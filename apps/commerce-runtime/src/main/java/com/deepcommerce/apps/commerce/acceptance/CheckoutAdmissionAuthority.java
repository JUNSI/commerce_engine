package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;

/** Deployment authority for a caller's delegated checkout access and trusted quote. */
public interface CheckoutAdmissionAuthority {
    /**
     * Authorize this caller's delegated buyer/cart and channel against a selling scope.
     * This check runs on every request, including replay, and does not obtain or refresh a quote.
     */
    TransactionScope authorize(Caller caller, CheckoutOrderInput input);

    /** Build the accepted draft from the scoped cart and a trusted quote within the local command transaction. */
    Order prepareDraft(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input);
}
