package com.deepcommerce.payment.domain.ownership;

import java.util.Objects;

/** CE's reference to an approved payment merchant, independent of a selling legal entity. */
public record PaymentMerchantId(String value) {
    public PaymentMerchantId {
        Objects.requireNonNull(value, "merchantId");
        if (value.isBlank() || !value.strip().equals(value) || value.codePointCount(0, value.length()) > 64) {
            throw new IllegalArgumentException("merchantId must contain 1 to 64 characters without surrounding whitespace");
        }
    }
}
