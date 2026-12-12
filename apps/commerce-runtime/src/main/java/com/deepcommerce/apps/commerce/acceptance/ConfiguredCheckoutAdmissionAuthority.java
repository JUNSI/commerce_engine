package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CheckoutDelegation;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Uses the signed checkout delegation and the existing Commerce selling-scope assignments. */
@Component
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.checkout.delegation", name = "enabled", havingValue = "true")
class ConfiguredCheckoutAdmissionAuthority implements CheckoutAdmissionAuthority {
    private final ServiceScopeGrants grants;
    private final CommerceOwnershipOperations ownership;

    ConfiguredCheckoutAdmissionAuthority(Environment environment, CommerceOwnershipOperations ownership) {
        this.grants = ServiceScopeGrants.load(environment, "ce.checkout.delegation");
        this.ownership = ownership;
    }

    @Override
    public TransactionScope authorize(Caller caller, CheckoutOrderInput input) {
        var delegation = authorizeDelegation(caller);
        if (!delegation.cartId().equals(input.cartId()) || !delegation.channel().equals(input.channel())) {
            throw forbidden();
        }
        var scope = delegation.scope();
        requireBuyer(delegation, ownership.findCartByNumber(caller, scope, input.cartId()));
        return scope;
    }

    CheckoutDelegation authorizeDelegation(Caller caller) {
        var delegation = caller.checkoutDelegation();
        if (delegation == null || !grants.allows(caller, delegation.scope())) {
            throw forbidden();
        }
        return delegation;
    }

    @Override
    public PreparedCheckout prepare(Caller caller, TransactionScope scope, Cart cart, CheckoutOrderInput input) {
        var delegation = caller.checkoutDelegation();
        requireBuyer(delegation, cart);
        var order = new Order();
        order.setOrderNo(UUID.randomUUID().toString().replace("-", ""));
        order.setStatus("DRAFT");
        order.setDraftOrder(true);
        order.setGuest(false);
        order.setChannel(input.channel());
        order.setCustomerId(delegation.buyerId());
        order.setCustomerExternalId(cart.getCustomerExternalId());
        order.setStoreCode(cart.getStore());
        order.setBoutiqueCode(cart.getBoutiqueCode());
        order.setSalesRepLegacyId(cart.getCreatedBySalesRepId());
        order.setPosId(input.posId());
        order.setCorporateOrder(input.corporateFieldsJson() != null);
        return new PreparedCheckout(delegation.quoteId(), order);
    }

    private static void requireBuyer(CheckoutDelegation delegation, Cart cart) {
        if (Boolean.TRUE.equals(cart.getGuest()) || !Long.toString(delegation.buyerId()).equals(cart.getCustomerId())) {
            throw forbidden();
        }
    }

    private static DcException forbidden() {
        return new DcException(DcErrorCode.FORBIDDEN);
    }
}
