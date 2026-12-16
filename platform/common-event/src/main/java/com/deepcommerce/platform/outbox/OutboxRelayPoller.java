package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import io.cloudevents.core.provider.EventFormatProvider;
import io.cloudevents.jackson.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** At-least-once delivery: an ACK followed by a crash may publish the same event again. */
@Slf4j
@org.springframework.stereotype.Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnBean(OutboxEventRepository.class)
public class OutboxRelayPoller {
    private final OutboxLeaseService leases;
    private final RabbitTemplate rabbit;
    private final Duration lease;
    private final long confirmTimeoutMs;

    public OutboxRelayPoller(OutboxLeaseService leases, RabbitTemplate rabbit,
                            @Value("${outbox.relay.lease-ms:30000}") long leaseMs,
                            @Value("${outbox.relay.confirm-timeout-ms:10000}") long confirmTimeoutMs) {
        if (confirmTimeoutMs <= 0 || leaseMs <= confirmTimeoutMs) {
            throw new IllegalArgumentException("Outbox lease must exceed the positive confirmation timeout");
        }
        this.leases = leases;
        this.rabbit = rabbit;
        this.lease = Duration.ofMillis(leaseMs);
        this.confirmTimeoutMs = confirmTimeoutMs;
        if (!rabbit.isMandatoryFor(new Message(new byte[0], new MessageProperties()))
                || !rabbit.getConnectionFactory().isPublisherConfirms()
                || !rabbit.getConnectionFactory().isPublisherReturns()) {
            throw new IllegalStateException("Outbox requires mandatory routing, correlated confirms and returns");
        }
    }

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay-ms:100}")
    public void pollAndRelay() {
        for (int count = 0; count < 100 && !Thread.currentThread().isInterrupted(); count++) {
            var candidate = leases.claim(lease);
            if (candidate.isEmpty()) return;
            relay(candidate.get());
        }
    }

    private void relay(OutboxLeaseService.Claim claim) {
        var event = claim.event();
        try {
            var cloudEvent = CloudEventUtils.fromOutbox(event);
            byte[] payload = EventFormatProvider.getInstance().resolveFormat(JsonFormat.CONTENT_TYPE).serialize(cloudEvent);
            var properties = new MessageProperties();
            properties.setContentType(JsonFormat.CONTENT_TYPE);
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            properties.setMessageId(event.getEventId());
            var correlation = new CorrelationData(claim.token());
            rabbit.send("domain.events", event.getDestination() != null ? event.getDestination() : event.getEventType(),
                    new Message(payload, properties), correlation);
            // Spring completes this future only after populating a mandatory return, if any.
            var confirm = correlation.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (confirm.isAck() && correlation.getReturned() == null) {
                if (!leases.complete(claim)) log.warn("Outbox lease expired before completion: {}", event.getEventId());
            } else {
                log.warn("Outbox publication retained: id={} ack={} returned={}", event.getEventId(),
                        confirm.isAck(), correlation.getReturned() != null);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            // Keep the durable row and lease; a subsequent relay can reclaim after DB-time expiry.
            log.warn("Outbox publication retained: id={} failure={}", event.getEventId(), failure.getClass().getSimpleName());
        }
    }
}
