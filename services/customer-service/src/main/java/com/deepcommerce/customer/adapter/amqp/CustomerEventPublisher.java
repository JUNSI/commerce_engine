package com.deepcommerce.customer.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Customer domain event publisher using the Outbox pattern.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CustomerEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("customer");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(payload));
        event.setDestination("customer.events");
        outboxRepository.save(event);
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishCustomerRegistered(String customerNo, String email, String tier) {
        log.info("Publishing customer.registered for {}", customerNo);
        saveEvent("customer.registered.v1", customerNo, Map.of(
                "customerNo", customerNo,
                "email", email,
                "tier", tier,
                "traceId", TraceContext.getOrCreate()
        ));
    }

    public void publishCustomerProfileUpdated(String customerNo, String changedFields) {
        log.info("Publishing customer.profile.updated for {}", customerNo);
        saveEvent("customer.profile.updated.v1", customerNo, Map.of(
                "customerNo", customerNo,
                "changedFields", changedFields
        ));
    }

    public void publishCustomerBound(String customerNo, String channel, String externalId) {
        log.info("Publishing customer.bound for {} channel {}", customerNo, channel);
        saveEvent("customer.bound.v1", customerNo, Map.of(
                "customerNo", customerNo,
                "channel", channel,
                "externalId", externalId
        ));
    }

    public void publishCustomerConsentChanged(String customerNo, String consentType, Boolean granted) {
        log.info("Publishing customer.consent.changed for {} type {}", customerNo, consentType);
        saveEvent("customer.consent.changed.v1", customerNo, Map.of(
                "customerNo", customerNo,
                "consentType", consentType,
                "granted", granted
        ));
    }
}
