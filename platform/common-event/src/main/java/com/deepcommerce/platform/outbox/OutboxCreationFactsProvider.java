package com.deepcommerce.platform.outbox;

public interface OutboxCreationFactsProvider {
    OutboxCreationFacts forAggregate(String aggregateType, String aggregateId);
}
