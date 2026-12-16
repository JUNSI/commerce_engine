package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** One provisioned queue per subscription. The deployment must restrict publishers and bind retries. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ce.inbox.enabled", havingValue = "true")
public class InboxSubscriptionConfiguration {
    /** The application owns the producer/tenant allowlist and the local transactional effect. */
    public interface Subscription {
        String consumer();
        String eventType();
        boolean accepts(CloudEvent event);
        void apply(CloudEvent event) throws Exception;
    }

    @Bean
    SimpleMessageListenerContainer inboxContainer(InboxProcessor processor, RabbitTemplate publisher,
            Subscription subscription, @Value("${spring.application.name}") String service,
            @Value("${ce.inbox.queue}") String queue) {
        if (queue == null || queue.isBlank() || !queue.equals(queue.strip())) {
            throw new IllegalArgumentException("An explicit Inbox queue is required");
        }
        var listener = new InboxRabbitListener(processor, publisher, service, subscription, Duration.ofSeconds(5));
        var container = new SimpleMessageListenerContainer(publisher.getConnectionFactory());
        container.setQueueNames(queue);
        container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        container.setPrefetchCount(1);
        container.setMissingQueuesFatal(true);
        container.setDefaultRequeueRejected(true);
        container.setMessageListener(listener);
        return container;
    }
}
