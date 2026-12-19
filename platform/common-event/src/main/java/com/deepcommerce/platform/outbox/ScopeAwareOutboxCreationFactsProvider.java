package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;

/**
 * Default production {@link OutboxCreationFactsProvider}.
 *
 * <p>Reads the trusted request scope from {@link TransactionScopeContext} and tracing
 * metadata from {@link TraceContext}. It deliberately fails closed when no tenant scope is
 * bound, so events can never be persisted without ownership facts.</p>
 */
public class ScopeAwareOutboxCreationFactsProvider implements OutboxCreationFactsProvider {

    private final String sourceService;

    public ScopeAwareOutboxCreationFactsProvider(String sourceService) {
        if (sourceService == null || sourceService.isBlank()) {
            throw new IllegalArgumentException("sourceService is required");
        }
        this.sourceService = sourceService;
    }

    @Override
    public OutboxCreationFacts forAggregate(String aggregateType, String aggregateId) {
        TransactionScope scope = TransactionScopeContext.require();
        return new OutboxCreationFacts(
            scope.getTenantId(),
            sourceService,
            null,
            TraceContext.getTraceId().orElseGet(TraceContext::getOrCreate),
            TraceContext.getReleaseId().orElse(null),
            TraceContext.getCorrelationId().orElse(null),
            TraceContext.getChannel().orElse(null),
            TraceContext.getStoreCode().orElse(null),
            TraceContext.getBizKey().orElse(null)
        );
    }
}
