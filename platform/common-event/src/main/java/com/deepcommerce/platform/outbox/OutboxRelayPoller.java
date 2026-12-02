package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.cloudevents.CloudEventUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.Duration;

/** At-least-once delivery: an ACK followed by a crash may publish the same event again. */
@Slf4j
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
            var receipt = ConfirmedOutboxPublisher.publish(rabbit, "domain.events",
                    event.getDestination() != null ? event.getDestination() : event.getEventType(),
                    cloudEvent, claim.token(), Duration.ofMillis(confirmTimeoutMs));
            if (receipt.routed()) {
                if (!leases.complete(claim)) log.warn("Outbox lease expired before completion: {}", event.getEventId());
            } else {
                log.warn("Outbox publication retained: id={} ack={} returned={}", event.getEventId(),
                        receipt.acknowledged(), receipt.returned());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            // Keep the durable row and lease; a subsequent relay can reclaim after DB-time expiry.
            log.warn("Outbox publication retained: id={}", event.getEventId(), failure);
        }
    }
}
