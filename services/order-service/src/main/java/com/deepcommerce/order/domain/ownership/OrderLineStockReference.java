package com.deepcommerce.order.domain.ownership;

import java.util.Objects;

/** A captured external reference. An absent reservation records no reservation claim. */
public record OrderLineStockReference(String stockOwnerId, String stockNodeId, String externalReservationId) {
    public OrderLineStockReference {
        requireReference(stockOwnerId, "stockOwnerId");
        requireReference(stockNodeId, "stockNodeId");
        if (externalReservationId != null) {
            requireReference(externalReservationId, "externalReservationId");
        }
    }

    private static void requireReference(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || !value.strip().equals(value) || value.codePointCount(0, value.length()) > 128) {
            throw new IllegalArgumentException(name + " must contain 1 to 128 characters without surrounding whitespace");
        }
    }
}
