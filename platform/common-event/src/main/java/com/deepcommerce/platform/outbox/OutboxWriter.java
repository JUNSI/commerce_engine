package com.deepcommerce.platform.outbox;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxWriter {
    private final OutboxEventRepository repository;
    private final ObjectProvider<OutboxCreationFactsProvider> providers;

    public OutboxWriter(OutboxEventRepository repository, ObjectProvider<OutboxCreationFactsProvider> providers) {
        this.repository = repository;
        this.providers = providers;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent enqueue(String aggregateType, String aggregateId, String eventType,
                               String payload, String destination) {
        var provider = providers.getIfUnique();
        if (provider == null) {
            throw new IllegalStateException("Trusted Outbox creation facts provider is unavailable");
        }
        return append(provider.forAggregate(aggregateType, aggregateId), aggregateType, aggregateId,
                eventType, payload, destination);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent append(OutboxCreationFacts facts, String aggregateType, String aggregateId,
                              String eventType, String payload, String destination) {
        return repository.save(OutboxEvent.create(facts, aggregateType, aggregateId, eventType, payload, destination));
    }
}
