package com.deepcommerce.platform.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxReliabilityTest {

    @Mock
    private OutboxEventRepository repository;

    @Mock
    private org.springframework.beans.factory.ObjectProvider<OutboxCreationFactsProvider> providers;

    @InjectMocks
    private OutboxWriter outboxWriter;

    @Test
    void tenantUsesTheSharedCodePointBoundaryWithoutFallbackOrNormalization() {
        String max = "\uD840\uDC00".repeat(64);
        for (String value : new String[]{max, "DEFAULT", "Default", "Tenant-A", "tenant-a", "e\u0301"}) {
            var facts = new OutboxCreationFacts(value, "svc", 1L, "trace", "release", null, null, null, null);
            assertThat(facts.tenantId()).isEqualTo(value);
        }
        for (String invalid : new String[]{null, "", " ", "default", " T", "T ", "*", "T*B",
                "T\nB", "\uD840", "\uDC00", max + "a", "a".repeat(65)}) {
            assertThatThrownBy(() -> new OutboxCreationFacts(invalid, "svc", 1L, "trace", "release",
                    null, null, null, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tenantId");
        }
    }

    @Test
    void enqueueRequiresExistingTransaction() {
        assertThatThrownBy(() -> outboxWriter.enqueue("order", "123", "OrderCreated", "{}", "orders"))
            .isInstanceOf(Exception.class);
    }

    @Test
    void enqueueUsesCreationFactsProvider() {
        OutboxCreationFactsProvider provider = (aggregateType, aggregateId) ->
            new OutboxCreationFacts("tenant-1", "test-service", 1L, "trace-1", "rel-1", "corr-1", "WEB", "STORE-1", "biz-1");
        when(providers.getIfUnique()).thenReturn(provider);
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        OutboxEvent event = outboxWriter.enqueue("order", "123", "OrderCreated", "{}", "orders");
        assertThat(event).isNotNull();
        assertThat(event.getTenantId()).isEqualTo("tenant-1");
    }

    @Test
    void appendDirectlyWithFacts() {
        OutboxCreationFacts facts = new OutboxCreationFacts("t1", "svc", 1L, "tr1", "rl1", "cr1", "ch", "sc", "bk");
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        OutboxEvent event = outboxWriter.append(facts, "order", "123", "OrderCreated", "{}", "orders");
        assertThat(event).isNotNull();
        assertThat(event.getSourceService()).isEqualTo("svc");
    }
}
