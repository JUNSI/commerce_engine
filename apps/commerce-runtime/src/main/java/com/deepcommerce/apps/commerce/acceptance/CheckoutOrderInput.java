package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;

import java.math.BigDecimal;
import java.util.Objects;

/** The recognized order request fields, with the declared transport channel attached. */
public record CheckoutOrderInput(String channel, String cartId, Address shippingAddress, boolean draft,
        String posId, Invoice invoice, String corporateFieldsJson) {
    public record Address(String name, String phone, String city, String detail, String boutiqueCode,
            String pickupLocationRef, BigDecimal latitude, BigDecimal longitude, String district, String regionCode) {}

    public record Invoice(String type, String title) {}

    byte[] digest() {
        // A committed response can be retried across checkout implementation upgrades.
        return ScopedCommandReceipts.digest("checkout-http-v1", channel, cartId, Boolean.toString(draft), posId,
                shippingAddress.name(), shippingAddress.phone(), shippingAddress.city(), shippingAddress.detail(),
                shippingAddress.boutiqueCode(), shippingAddress.pickupLocationRef(),
                Objects.toString(shippingAddress.latitude(), null), Objects.toString(shippingAddress.longitude(), null),
                shippingAddress.district(), shippingAddress.regionCode(),
                Boolean.toString(invoice != null), invoice == null ? null : invoice.type(), invoice == null ? null : invoice.title(),
                corporateFieldsJson);
    }
}
