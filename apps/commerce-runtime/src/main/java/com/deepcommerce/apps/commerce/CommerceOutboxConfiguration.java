package com.deepcommerce.apps.commerce;

import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.outbox.OutboxLeaseService;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import com.deepcommerce.platform.outbox.OutboxWriter;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@Import(OutboxWriter.class)
class CommerceOutboxConfiguration {
    @Configuration(proxyBeanMethods = false)
    @Profile("commerce-worker")
    @EnableScheduling
    static class Worker {
        @Bean
        TopicExchange commerceDomainEvents() {
            return new TopicExchange("domain.events", true, false);
        }

        @Bean
        OutboxLeaseService outboxLeaseService(OutboxEventRepository repository, PlatformTransactionManager manager) {
            return new OutboxLeaseService(repository, manager);
        }

        @Bean
        OutboxRelayPoller outboxRelayPoller(OutboxLeaseService leases, RabbitTemplate rabbit,
                @Value("${outbox.relay.lease-ms:30000}") long leaseMs,
                @Value("${outbox.relay.confirm-timeout-ms:10000}") long timeoutMs) {
            return new OutboxRelayPoller(leases, rabbit, leaseMs, timeoutMs);
        }
    }
}
