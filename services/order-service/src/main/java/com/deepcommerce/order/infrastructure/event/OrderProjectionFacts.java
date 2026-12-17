package com.deepcommerce.order.infrastructure.event;

import com.deepcommerce.platform.outbox.OutboxCreationFacts;

/**
 * Resolve both identifiers against the same locked order, its assigned ownership and pinned release.
 * Implementations must fail on mismatch and return the original order number as the business key.
 * Numeric order numbers are opaque. Never retry a failed lookup using the other identifier.
 */
@FunctionalInterface
public interface OrderProjectionFacts {
    OutboxCreationFacts forProjection(long orderId, String orderNo);
}
