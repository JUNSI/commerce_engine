package com.deepcommerce.adminbff.infrastructure.metrics;

import com.deepcommerce.adminbff.application.RabbitMqMonitorService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RabbitQueueMetricsTest {

    @Test
    void registersQueueDepthAndConsumerGaugesFromProbeSnapshot() {
        RabbitMqMonitorService service = mock(RabbitMqMonitorService.class);
        when(service.coreQueueNames()).thenReturn(List.of("order.created"));
        when(service.dlqQueueNames()).thenReturn(List.of("order.created.dlq"));
        when(service.probeQueues()).thenReturn(List.of(
                new RabbitMqMonitorService.QueueInfo("order.created", 12, 3, "ACTIVE")));
        when(service.probeDlqQueues()).thenReturn(List.of(
                new RabbitMqMonitorService.DlqInfo("order.created.dlq", 2, "ACTIVE", "RabbitMQ DLX", null)));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new RabbitQueueMetrics(registry, service, "admin-bff-service");

        assertEquals(12d, registry.get("ce.rabbitmq.queue.messages")
                .tag("queue", "order.created").gauge().value());
        assertEquals(3d, registry.get("ce.rabbitmq.queue.consumers")
                .tag("queue", "order.created").gauge().value());
        assertEquals(2d, registry.get("ce.rabbitmq.dlq.messages")
                .tag("queue", "order.created.dlq").gauge().value());
    }

    @Test
    void isolatedQueueProbeFailureKeepsZeroMetrics() {
        RabbitMqMonitorService service = mock(RabbitMqMonitorService.class);
        when(service.coreQueueNames()).thenReturn(List.of("order.created"));
        when(service.dlqQueueNames()).thenReturn(List.of());
        when(service.probeQueues()).thenThrow(new IllegalStateException("broker down"));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new RabbitQueueMetrics(registry, service, "admin-bff-service");

        assertEquals(0d, registry.get("ce.rabbitmq.queue.messages")
                .tag("queue", "order.created").gauge().value());
    }
}
