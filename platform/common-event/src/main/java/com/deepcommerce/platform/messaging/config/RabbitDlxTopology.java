package com.deepcommerce.platform.messaging.config;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.HashMap;
import java.util.Map;

/**
 * RabbitMQ Dead-Letter Exchange (DLX) topology for delayed messaging.
 *
 * <p>Queues declared here are "delay buffers": messages sit with a TTL,
 * then are dead-lettered to {@code domain.events} exchange for normal consumption.
 *
 * <p>Supported delay scenarios:
 * <ul>
 *   <li>Payment waiting — 6 hours</li>
 *   <li>Order pending timeout — 30 minutes</li>
 *   <li>Inventory reservation timeout — 15 minutes</li>
 *   <li>Saga step timeout — 5 minutes</li>
 * </ul>
 */
@Configuration
@Import(DomainDlxExchangeConfiguration.class)
public class RabbitDlxTopology {

    public static final String DLX_EXCHANGE = DomainDlxExchangeConfiguration.DLX_EXCHANGE;
    public static final String DLQ_QUEUE = "dlq.domain.events";

    public static final String DELAY_PAYMENT_QUEUE = "delay.payment.waiting";
    public static final String DELAY_ORDER_QUEUE = "delay.order.pending";
    public static final String DELAY_INVENTORY_QUEUE = "delay.inventory.reservation";
    public static final String DELAY_SAGA_QUEUE = "delay.saga.step.timeout";

    public static final String DOMAIN_EVENTS_EXCHANGE = "domain.events";

    // TTL values in milliseconds
    public static final long TTL_PAYMENT_MS = 6 * 60 * 60 * 1000L;      // 6h
    public static final long TTL_ORDER_MS = 30 * 60 * 1000L;            // 30min
    public static final long TTL_INVENTORY_MS = 15 * 60 * 1000L;        // 15min
    public static final long TTL_SAGA_MS = 5 * 60 * 1000L;              // 5min

    @Bean("domainDeadLetterQueue")
    public Queue dlqQueue() {
        return QueueBuilder.durable(DLQ_QUEUE).build();
    }

    @Bean("domainDeadLetterBinding")
    public Binding dlqBinding(@Qualifier("dlxExchange") TopicExchange exchange) {
        return BindingBuilder.bind(dlqQueue()).to(exchange).with("#");
    }

    private Queue delayQueue(String name, long ttlMs, String routingKey) {
        Map<String, Object> args = new HashMap<>();
        args.put("x-message-ttl", ttlMs);
        args.put("x-dead-letter-exchange", DOMAIN_EVENTS_EXCHANGE);
        args.put("x-dead-letter-routing-key", routingKey);
        return QueueBuilder.durable(name).withArguments(args).build();
    }

    @Bean
    public Queue delayPaymentQueue() {
        return delayQueue(DELAY_PAYMENT_QUEUE, TTL_PAYMENT_MS, "payment.waiting.expired");
    }

    @Bean
    public Queue delayOrderQueue() {
        return delayQueue(DELAY_ORDER_QUEUE, TTL_ORDER_MS, "order.pending.expired");
    }

    @Bean
    public Queue delayInventoryQueue() {
        return delayQueue(DELAY_INVENTORY_QUEUE, TTL_INVENTORY_MS, "inventory.reservation.expired");
    }

    @Bean
    public Queue delaySagaQueue() {
        return delayQueue(DELAY_SAGA_QUEUE, TTL_SAGA_MS, "saga.step.timeout");
    }
}
