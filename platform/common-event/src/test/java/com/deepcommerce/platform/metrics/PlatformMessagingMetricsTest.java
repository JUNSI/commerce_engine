package com.deepcommerce.platform.metrics;

import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlatformMessagingMetricsTest {

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> providerOf(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }

    @Test
    void exposesOutboxDlqAndInboxGauges() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        when(outbox.countByProcessedAtIsNull()).thenReturn(42L);
        when(outbox.findOldestPendingCreatedAt()).thenReturn(Instant.now().minusSeconds(120));
        DeadLetterRepository dlq = mock(DeadLetterRepository.class);
        when(dlq.countByResolvedAtIsNull()).thenReturn(3L);
        ConsumedEventRepository inbox = mock(ConsumedEventRepository.class);
        when(inbox.countByOutcome(ConsumedEvent.InboxOutcome.PENDING)).thenReturn(7L);
        when(inbox.findOldestCreatedAtByOutcome(ConsumedEvent.InboxOutcome.PENDING))
                .thenReturn(Instant.now().minusSeconds(45));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new PlatformMessagingMetrics(providerOf(registry), providerOf(outbox), providerOf(dlq), providerOf(inbox),
                "commerce-runtime");

        assertEquals(42d, registry.get("ce.outbox.pending.events")
                .tag("application", "commerce-runtime").gauge().value());
        assertEquals(3d, registry.get("ce.dlq.unresolved.events")
                .tag("application", "commerce-runtime").gauge().value());
        assertEquals(7d, registry.get("ce.inbox.pending.events")
                .tag("application", "commerce-runtime").gauge().value());
        double lag = registry.get("ce.inbox.oldest.pending.age.seconds")
                .tag("application", "commerce-runtime").gauge().value();
        assertTrue(lag >= 40d && lag <= 60d, "unexpected inbox lag: " + lag);
    }

    @Test
    void repositoryFailureDoesNotBreakMetricsScrape() {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        when(outbox.countByProcessedAtIsNull()).thenThrow(new IllegalStateException("db unavailable"));
        when(outbox.findOldestPendingCreatedAt()).thenThrow(new IllegalStateException("db unavailable"));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new PlatformMessagingMetrics(providerOf(registry), providerOf(outbox), providerOf(null), providerOf(null),
                "payment-runtime");

        assertEquals(0d, registry.get("ce.outbox.pending.events")
                .tag("application", "payment-runtime").gauge().value());
    }
}
