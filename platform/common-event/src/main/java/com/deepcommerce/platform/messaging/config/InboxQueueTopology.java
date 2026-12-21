package com.deepcommerce.platform.messaging.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * Declares the runtime inbox queue and its CloudEvent type bindings on the
 * shared {@code domain.events} topic exchange. Only active when the inbox is enabled.
 */
@Configuration
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
public class InboxQueueTopology {

    @Value("${ce.inbox.queue:commerce.inbox}")
    private String queueName;

    @Value("${ce.inbox.routing-keys:payment.settlement.recorded.v1}")
    private String routingKeys;

    @Bean
    public Queue inboxQueue() {
        return QueueBuilder.durable(queueName).build();
    }

    @Bean
    public Declarables inboxBindings(Queue inboxQueue) {
        TopicExchange exchange = new TopicExchange(RetryDlxTopology.DOMAIN_EVENTS_EXCHANGE, true, false);
        List<Binding> bindings = Arrays.stream(routingKeys.split(","))
            .map(String::trim)
            .filter(key -> !key.isEmpty())
            .map(key -> BindingBuilder.bind(inboxQueue).to(exchange).with(key))
            .toList();
        return new Declarables(bindings);
    }
}
