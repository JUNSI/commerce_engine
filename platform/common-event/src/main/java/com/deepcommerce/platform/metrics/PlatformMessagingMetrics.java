package com.deepcommerce.platform.metrics;

import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * Registers SLO gauges for durable messaging tables:
 * outbox backlog, oldest outbox age, unresolved DLQ events, inbox pending backlog and inbox lag.
 * Gauges are read on Prometheus scrape; repository failures are isolated so metrics scraping
 * never breaks the application.
 */
@Slf4j
@Component
@ConditionalOnClass(MeterRegistry.class)
@ConditionalOnProperty(name = "ce.metrics.messaging.enabled", havingValue = "true", matchIfMissing = true)
public class PlatformMessagingMetrics {

    public PlatformMessagingMetrics(
            ObjectProvider<MeterRegistry> meterRegistryProvider,
            ObjectProvider<OutboxEventRepository> outboxRepositoryProvider,
            ObjectProvider<DeadLetterRepository> deadLetterRepositoryProvider,
            ObjectProvider<ConsumedEventRepository> consumedEventRepositoryProvider,
            @Value("${spring.application.name:unknown-service}") String application) {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        if (registry == null) {
            return;
        }
        OutboxEventRepository outbox = outboxRepositoryProvider.getIfAvailable();
        if (outbox != null) {
            gauge(registry, "ce.outbox.pending.events", "Unprocessed outbox events", application,
                    () -> safeLong(outbox::countByProcessedAtIsNull));
            gaugeDecimal(registry, "ce.outbox.oldest.pending.age.seconds", "Age of oldest pending outbox event", application,
                    () -> ageSeconds(() -> outbox.findOldestPendingCreatedAt()));
        }
        DeadLetterRepository deadLetters = deadLetterRepositoryProvider.getIfAvailable();
        if (deadLetters != null) {
            gauge(registry, "ce.dlq.unresolved.events", "Unresolved dead letter events", application,
                    () -> safeLong(deadLetters::countByResolvedAtIsNull));
        }
        ConsumedEventRepository consumed = consumedEventRepositoryProvider.getIfAvailable();
        if (consumed != null) {
            gauge(registry, "ce.inbox.pending.events", "Pending inbox events", application,
                    () -> safeLong(() -> consumed.countByOutcome(ConsumedEvent.InboxOutcome.PENDING)));
            gaugeDecimal(registry, "ce.inbox.oldest.pending.age.seconds", "Age of oldest pending inbox event", application,
                    () -> ageSeconds(() -> consumed.findOldestCreatedAtByOutcome(ConsumedEvent.InboxOutcome.PENDING)));
        }
    }

    private static void gauge(MeterRegistry registry, String name, String description, String application,
                              Supplier<Long> supplier) {
        Gauge.builder(name, supplier, value -> value.get() == null ? 0d : value.get().doubleValue())
                .description(description)
                .tag("application", application)
                .strongReference(true)
                .register(registry);
    }

    private static void gaugeDecimal(MeterRegistry registry, String name, String description, String application,
                                     Supplier<Double> supplier) {
        Gauge.builder(name, supplier, value -> value.get() == null ? 0d : value.get())
                .description(description)
                .tag("application", application)
                .strongReference(true)
                .register(registry);
    }

    private static long safeLong(Supplier<Long> supplier) {
        try {
            Long value = supplier.get();
            return value == null ? 0L : Math.max(value, 0L);
        } catch (RuntimeException e) {
            log.debug("Messaging metric query failed: {}", e.getMessage());
            return 0L;
        }
    }

    private static double ageSeconds(Supplier<Instant> supplier) {
        try {
            Instant oldest = supplier.get();
            if (oldest == null) {
                return 0d;
            }
            return Math.max(0d, Duration.between(oldest, Instant.now()).toMillis() / 1000d);
        } catch (RuntimeException e) {
            log.debug("Messaging age metric query failed: {}", e.getMessage());
            return 0d;
        }
    }
}
