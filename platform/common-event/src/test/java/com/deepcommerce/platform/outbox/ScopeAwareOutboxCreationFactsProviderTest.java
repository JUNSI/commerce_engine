package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScopeAwareOutboxCreationFactsProviderTest {

    @AfterEach
    void clean() {
        TransactionScopeContext.clear();
        TraceContext.clear();
    }

    @Test
    void failsClosedWithoutScope() {
        var provider = new ScopeAwareOutboxCreationFactsProvider("commerce-runtime");
        assertThrows(IllegalStateException.class, () -> provider.forAggregate("order", "1"));
    }

    @Test
    void buildsFactsFromTrustedScopeAndTraceContext() {
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("a").marketId("CN").sellingEntityId("SE-1").build());
        TraceContext.setTraceId("trace-1");
        TraceContext.setReleaseId("rel-9");
        TraceContext.setChannel("WEB");
        TraceContext.setStoreCode("STORE-1");

        var provider = new ScopeAwareOutboxCreationFactsProvider("commerce-runtime");
        OutboxCreationFacts facts = provider.forAggregate("order", "ORD-1");

        assertEquals("maison-a", facts.tenantId());
        assertEquals("commerce-runtime", facts.sourceService());
        assertEquals("trace-1", facts.traceId());
        assertEquals("rel-9", facts.releaseId());
        assertEquals("WEB", facts.channel());
        assertEquals("STORE-1", facts.storeCode());
    }
}
