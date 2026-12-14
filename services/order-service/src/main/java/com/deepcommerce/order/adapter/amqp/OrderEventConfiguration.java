package com.deepcommerce.order.adapter.amqp;

import com.deepcommerce.order.application.service.OrderService;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OrderEventConfiguration {
    static final String PAYMENT = "order.payment.completed";
    static final String ALLOCATION = "order.oms.allocated";
    static final String DELIVERY = "order.logistics.delivered";

    // Keep the durable queues on broker reconnect even when this process must not consume.
    @Bean
    Declarables legacyOrderQueues() {
        return new Declarables(new Queue(PAYMENT), new Queue(ALLOCATION), new Queue(DELIVERY));
    }

    // The old handlers know only a numeric ID. Never accept and discard an unscoped event.
    @Bean
    @ConditionalOnProperty(name = "ce.order.checkout-cutover.enabled", havingValue = "false", matchIfMissing = true)
    OrderEventListener orderEventListener(OrderService service) {
        return new OrderEventListener(service);
    }
}
