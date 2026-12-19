package com.deepcommerce.platform.messaging.config;

import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Single declaration shared by delayed-message and service-retry topologies.
 *
 * <p>The global DLQ's {@code #} binding requires topic semantics. An existing
 * direct exchange with this name is incompatible: normal RabbitAdmin declaration
 * must fail. Do not delete/recreate it automatically; existing queues/messages
 * require an explicitly planned operator migration before activation.
 */
@Configuration(proxyBeanMethods = false)
public class DomainDlxExchangeConfiguration {
    public static final String DLX_EXCHANGE = "domain.events.dlx";

    @Bean
    public TopicExchange dlxExchange() {
        return ExchangeBuilder.topicExchange(DLX_EXCHANGE).durable(true).build();
    }
}
