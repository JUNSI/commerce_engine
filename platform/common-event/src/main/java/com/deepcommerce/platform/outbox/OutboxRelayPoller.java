package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@ConditionalOnBean(OutboxEventRepository.class)
@ConditionalOnProperty(name = "ce.outbox.relay.enabled", havingValue = "true")
@RequiredArgsConstructor
public class OutboxRelayPoller {

    private final OutboxEventRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;

    @Value("${spring.application.name:unknown-service}")
    private String sourceService;

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay-ms:100}")
    @Transactional
    public void pollAndRelay() {
        List<OutboxEvent> events = outboxRepository.findTop100ByProcessedAtIsNullOrderByCreatedAtAsc();
        if (events.isEmpty()) {
            return;
        }
        log.debug("Outbox relay: {} events to publish", events.size());
        int successCount = 0;
        for (OutboxEvent event : events) {
            try {
                CloudEvent cloudEvent = CloudEventUtils.build(
                        sourceService,
                        event.getEventType(),
                        event.getAggregateType(),
                        event.getAggregateId(),
                        event.getPayload().getBytes(StandardCharsets.UTF_8),
                        event.getEventVersion() != null ? event.getEventVersion() : "1.0",
                        event.getAggregateVersion(),
                        event.getEventId()
                );

                String routingKey = event.getDestination() != null ? event.getDestination() : event.getEventType();
                org.springframework.amqp.rabbit.connection.CorrelationData correlationData =
                        new org.springframework.amqp.rabbit.connection.CorrelationData(
                                sourceService + ":" + event.getId());

                byte[] payload = EventFormatProvider.getInstance()
                        .resolveFormat(JsonFormat.CONTENT_TYPE)
                        .serialize(cloudEvent);
                MessageProperties props = new MessageProperties();
                props.setContentType(JsonFormat.CONTENT_TYPE);
                Message message = new Message(payload, props);

                rabbitTemplate.convertAndSend("domain.events", routingKey, message, correlationData);
                outboxRepository.markProcessed(event.getId(), Instant.now());
                successCount++;
                log.debug("Relayed outbox event id={} type={}", event.getId(), event.getEventType());
            } catch (Exception e) {
                log.error("Failed to relay outbox event id={}", event.getId(), e);
            }
        }
        if (successCount > 0) {
            log.info("Outbox relay batch: {}/{} events published", successCount, events.size());
        }
    }
}
