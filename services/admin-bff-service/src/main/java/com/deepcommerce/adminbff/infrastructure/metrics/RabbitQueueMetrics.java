package com.deepcommerce.adminbff.infrastructure.metrics;

import com.deepcommerce.adminbff.application.RabbitMqMonitorService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Exposes RabbitMQ queue depth / consumer gauges for SLO dashboards and alerts.
 * Metrics are refreshed on scrape with a short cache window to avoid probing the broker
 * once per gauge; broker errors never fail actuator scraping.
 */
@Component
public class RabbitQueueMetrics {

    private static final long CACHE_TTL_MILLIS = 10_000L;

    private final RabbitMqMonitorService monitorService;
    private final String application;
    private final Object refreshLock = new Object();
    private volatile Snapshot snapshot = new Snapshot(Map.of(), Map.of(), Map.of(), 0L);

    public RabbitQueueMetrics(MeterRegistry meterRegistry,
                              RabbitMqMonitorService monitorService,
                              @Value("${spring.application.name:admin-bff-service}") String application) {
        this.monitorService = monitorService;
        this.application = application;
        for (String queue : monitorService.coreQueueNames()) {
            Gauge.builder("ce.rabbitmq.queue.messages", this, metrics -> metrics.messagesFor(queue))
                    .description("RabbitMQ queue depth")
                    .tag("application", application)
                    .tag("queue", queue)
                    .register(meterRegistry);
            Gauge.builder("ce.rabbitmq.queue.consumers", this, metrics -> metrics.consumersFor(queue))
                    .description("RabbitMQ queue consumer count")
                    .tag("application", application)
                    .tag("queue", queue)
                    .register(meterRegistry);
        }
        for (String dlq : monitorService.dlqQueueNames()) {
            Gauge.builder("ce.rabbitmq.dlq.messages", this, metrics -> metrics.dlqFor(dlq))
                    .description("RabbitMQ dead-letter queue depth")
                    .tag("application", application)
                    .tag("queue", dlq)
                    .register(meterRegistry);
        }
    }

    private Snapshot current() {
        Snapshot existing = snapshot;
        long now = System.currentTimeMillis();
        if (existing != null && now - existing.loadedAtMillis() < CACHE_TTL_MILLIS) {
            return existing;
        }
        synchronized (refreshLock) {
            existing = snapshot;
            now = System.currentTimeMillis();
            if (existing != null && now - existing.loadedAtMillis() < CACHE_TTL_MILLIS) {
                return existing;
            }
            Map<String, Double> messages = new LinkedHashMap<>();
            Map<String, Double> consumers = new LinkedHashMap<>();
            Map<String, Double> dlqs = new LinkedHashMap<>();
            try {
                for (RabbitMqMonitorService.QueueInfo queue : monitorService.probeQueues()) {
                    boolean active = "ACTIVE".equalsIgnoreCase(queue.status());
                    messages.put(queue.name(), active ? (double) queue.messages() : 0d);
                    consumers.put(queue.name(), active ? (double) queue.consumers() : 0d);
                }
            } catch (RuntimeException ignored) {
                // Isolated: keep gauges at 0 when broker is unavailable.
            }
            try {
                for (RabbitMqMonitorService.DlqInfo dlq : monitorService.probeDlqQueues()) {
                    boolean active = "ACTIVE".equalsIgnoreCase(dlq.status());
                    dlqs.put(dlq.queue(), active ? (double) dlq.messageCount() : 0d);
                }
            } catch (RuntimeException ignored) {
                // Isolated: keep gauges at 0 when broker is unavailable.
            }
            Snapshot refreshed = new Snapshot(messages, consumers, dlqs, System.currentTimeMillis());
            snapshot = refreshed;
            return refreshed;
        }
    }

    double messagesFor(String queue) {
        return current().messages().getOrDefault(queue, 0d);
    }

    double consumersFor(String queue) {
        return current().consumers().getOrDefault(queue, 0d);
    }

    double dlqFor(String queue) {
        return current().dlqs().getOrDefault(queue, 0d);
    }

    private record Snapshot(Map<String, Double> messages, Map<String, Double> consumers,
                            Map<String, Double> dlqs, long loadedAtMillis) {
    }
}
