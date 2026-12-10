package com.deepcommerce.cart.adapter.amqp;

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
 * Cart domain event publisher using the Outbox pattern.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CartEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("cart");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(payload));
        event.setDestination("cart.events");
        outboxRepository.save(event);
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishCartCreated(String cartNo, String type, String channel, String customerId) {
        log.info("Publishing cart.created for {}", cartNo);
        java.util.HashMap<String, Object> payload = new java.util.HashMap<>();
        payload.put("cartNo", cartNo);
        payload.put("type", type);
        payload.put("channel", channel);
        payload.put("customerId", customerId);
        payload.put("traceId", TraceContext.getOrCreate());
        saveEvent("cart.created.v1", cartNo, payload);
    }

    public void publishCartUpdated(String cartNo, String actionType) {
        log.info("Publishing cart.updated for {} action {}", cartNo, actionType);
        saveEvent("cart.updated.v1", cartNo, Map.of(
                "cartNo", cartNo,
                "actionType", actionType
        ));
    }

    public void publishCartCheckedOut(String cartNo, String totalAmount, String currency) {
        log.info("Publishing cart.checkedout for {}", cartNo);
        saveEvent("cart.checkedout.v1", cartNo, Map.of(
                "cartNo", cartNo,
                "totalAmount", totalAmount,
                "currency", currency
        ));
    }

    public void publishCartSplit(String masterCartNo, String checkoutCartNo, int lineCount) {
        log.info("Publishing cart.split for master {} checkout {}", masterCartNo, checkoutCartNo);
        saveEvent("cart.split.v1", masterCartNo, Map.of(
                "masterCartNo", masterCartNo,
                "checkoutCartNo", checkoutCartNo,
                "lineCount", lineCount
        ));
    }

    public void publishCartAbandoned(String cartNo) {
        log.info("Publishing cart.abandoned for {}", cartNo);
        saveEvent("cart.abandoned.v1", cartNo, Map.of("cartNo", cartNo));
    }
}
