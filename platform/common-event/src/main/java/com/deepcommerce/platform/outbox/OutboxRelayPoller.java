package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@ConditionalOnBean(OutboxEventRepository.class)
@ConditionalOnProperty(name = "ce.outbox.relay.enabled", havingValue = "true")
@RequiredArgsConstructor
public class OutboxRelayPoller {

    private final OutboxLeaseService leaseService;
    private final RabbitTemplate rabbitTemplate;

    @Value("${spring.application.name:unknown-service}")
    private String sourceService;

    @Value("${ce.outbox.relay.lease-seconds:30}")
    private long leaseSeconds;

    @Value("${ce.outbox.relay.confirm-timeout-seconds:3}")
    private long confirmTimeoutSeconds;

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay-ms:100}")
    public void pollAndRelay() {
        List<OutboxLeaseService.Claim> claims = leaseService.claim(Duration.ofSeconds(Math.max(leaseSeconds, 5)));
        if (claims.isEmpty()) {
            return;
        }
        int successCount = 0;
        for (OutboxLeaseService.Claim claim : claims) {
            OutboxEvent event = claim.event();
            try {
                CloudEvent cloudEvent = CloudEventUtils.build(
                        firstNonBlank(event.getSourceService(), sourceService),
                        event.getEventType(),
                        event.getAggregateType(),
                        event.getAggregateId(),
                        event.getPayload().getBytes(StandardCharsets.UTF_8),
                        event.getEventVersion() != null ? event.getEventVersion() : "1.0",
                        event.getAggregateVersion(),
                        firstNonBlank(event.getEventId(), "outbox-" + event.getId()),
                        firstNonBlank(event.getTenantId(), "default"),
                        event.getTraceId(),
                        event.getCorrelationId(),
                        event.getChannel(),
                        event.getStoreCode(),
                        event.getBizKey()
                );

                String routingKey = event.getDestination() != null ? event.getDestination() : event.getEventType();
                CorrelationData correlationData = new CorrelationData(
                        event.getEventId() != null ? event.getEventId() : sourceService + ":" + event.getId());

                byte[] payload = EventFormatProvider.getInstance()
                        .resolveFormat(JsonFormat.CONTENT_TYPE)
                        .serialize(cloudEvent);
                MessageProperties props = new MessageProperties();
                props.setContentType(JsonFormat.CONTENT_TYPE);
                props.setMessageId(cloudEvent.getId());
                props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                Message message = new Message(payload, props);

                rabbitTemplate.convertAndSend("domain.events", routingKey, message, correlationData);
                awaitPublishConfirm(correlationData);
                boolean completed = leaseService.complete(claim);
                if (!completed) {
                    log.warn("Outbox lease expired before completion for event id={} type={}",
                        event.getId(), event.getEventType());
                }
                successCount++;
                log.debug("Relayed outbox event id={} type={} tenant={}",
                    event.getId(), event.getEventType(), event.getTenantId());
            } catch (Exception e) {
                log.error("Failed to relay outbox event id={} type={}; releasing lease for retry",
                    event.getId(), event.getEventType(), e);
                try {
                    leaseService.release(claim);
                } catch (Exception releaseError) {
                    log.warn("Failed to release outbox lease for id={}: {}", event.getId(), releaseError.getMessage());
                }
            }
        }
        if (successCount > 0) {
            log.info("Outbox relay batch: {}/{} events published", successCount, claims.size());
        }
    }

    private void awaitPublishConfirm(CorrelationData correlationData) throws Exception {
        var future = correlationData.getFuture();
        if (future == null) {
            return;
        }
        CorrelationData.Confirm confirm = future.get(Math.max(confirmTimeoutSeconds, 1), TimeUnit.SECONDS);
        if (confirm == null) {
            throw new IllegalStateException("Publisher confirm was not received");
        }
        if (!confirm.isAck()) {
            throw new IllegalStateException("Broker rejected message: " + confirm.getReason());
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
