package com.deepcommerce.platform.outbox;

/** Implemented by the trusted transaction/configuration boundary, never from request payload or polling MDC. */
@FunctionalInterface
public interface OutboxCreationFactsProvider {
    OutboxCreationFacts forAggregate(String aggregateType, String aggregateId);
}
