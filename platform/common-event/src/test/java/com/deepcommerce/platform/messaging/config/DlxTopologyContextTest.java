package com.deepcommerce.platform.messaging.config;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Exchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DlxTopologyContextTest {
    static final String SERVICE = "topology-control";

    static AnnotationConfigApplicationContext context(Class<?>... configurations) {
        var context = new AnnotationConfigApplicationContext();
        context.setAllowBeanDefinitionOverriding(false);
        context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("spring.application.name", SERVICE)));
        context.register(configurations);
        context.refresh();
        return context;
    }

    @Test
    void bothTopologiesCoexistWithOneTopicDlxAndDistinctPhysicalQueues() {
        try (var context = context(RabbitDlxTopology.class, RetryDlxTopology.class)) {
            assertThat(context.getBeansOfType(Exchange.class).values())
                    .filteredOn(exchange -> exchange.getName().equals("domain.events.dlx"))
                    .singleElement().isInstanceOf(TopicExchange.class)
                    .satisfies(exchange -> assertThat(exchange.isDurable()).isTrue());
            assertThat(context.getBeansOfType(Queue.class).values()).extracting(Queue::getName)
                    .containsExactlyInAnyOrder("dlq.domain.events", "delay.payment.waiting", "delay.order.pending",
                            "delay.inventory.reservation", "delay.saga.step.timeout",
                            "retry.topology-control.1", "retry.topology-control.2", "retry.topology-control.3", "dlx.topology-control");
            assertThat(context.getBeansOfType(Binding.class).values()).hasSize(2);
            assertBinding(context.getBean("domainDeadLetterBinding", Binding.class), "dlq.domain.events", "#");
            assertBinding(context.getBean("dlqBinding", Binding.class), "dlx.topology-control", "dlx.topology-control");
        }
    }

    @Test
    void eitherTopologyImportsTheSameSingleTopicProviderIndependently() {
        for (var configuration : new Class<?>[]{RabbitDlxTopology.class, RetryDlxTopology.class}) {
            try (var context = context(configuration)) {
                assertThat(context.getBeansOfType(Exchange.class).values())
                        .filteredOn(exchange -> exchange.getName().equals("domain.events.dlx"))
                        .singleElement().isInstanceOf(TopicExchange.class);
            }
        }
    }

    @Test
    void existingDelayAndRetryTtlsAndReentryRoutingKeysStayUnchanged() {
        try (var context = context(RabbitDlxTopology.class, RetryDlxTopology.class)) {
            assertDelay(context, "delayPaymentQueue", "delay.payment.waiting", 21_600_000L, "payment.waiting.expired");
            assertDelay(context, "delayOrderQueue", "delay.order.pending", 1_800_000L, "order.pending.expired");
            assertDelay(context, "delayInventoryQueue", "delay.inventory.reservation", 900_000L, "inventory.reservation.expired");
            assertDelay(context, "delaySagaQueue", "delay.saga.step.timeout", 300_000L, "saga.step.timeout");
            assertDelay(context, "retryQueue1", "retry.topology-control.1", 5_000L, "topology-control.retry.1");
            assertDelay(context, "retryQueue2", "retry.topology-control.2", 30_000L, "topology-control.retry.2");
            assertDelay(context, "retryQueue3", "retry.topology-control.3", 120_000L, "topology-control.retry.3");
        }
    }

    private static void assertBinding(Binding binding, String destination, String key) {
        assertThat(binding.getDestination()).isEqualTo(destination);
        assertThat(binding.getExchange()).isEqualTo("domain.events.dlx");
        assertThat(binding.getRoutingKey()).isEqualTo(key);
    }

    private static void assertDelay(AnnotationConfigApplicationContext context, String bean, String name, long ttl, String key) {
        var queue = context.getBean(bean, Queue.class);
        assertThat(queue.getName()).isEqualTo(name);
        assertThat(queue.getArguments()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "x-message-ttl", ttl, "x-dead-letter-exchange", "domain.events", "x-dead-letter-routing-key", key));
    }
}
