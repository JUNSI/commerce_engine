package com.deepcommerce.order.infrastructure.checkout;

/** Validated legacy order reference for a public detail lookup and its internal transport. */
public record CheckoutOrderReference(Kind kind, String value) {
    public enum Kind { ID, NUMBER }

    public CheckoutOrderReference {
        if (kind == null || value == null || !value.matches("[A-Za-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("Invalid order reference");
        }
        if (kind == Kind.ID && (Long.parseLong(value) <= 0 || !value.matches("[1-9][0-9]*"))) {
            throw new IllegalArgumentException("Invalid order ID");
        }
    }

    /** Preserve the legacy numeric HTTP ID while also accepting the Commerce order number. */
    public static CheckoutOrderReference http(String value) {
        Kind kind = value != null && value.matches("[1-9][0-9]{0,18}") ? Kind.ID : Kind.NUMBER;
        return new CheckoutOrderReference(kind, value);
    }

    public static CheckoutOrderReference number(String value) {
        return new CheckoutOrderReference(Kind.NUMBER, value);
    }

    public long id() {
        return Long.parseLong(value);
    }
}
