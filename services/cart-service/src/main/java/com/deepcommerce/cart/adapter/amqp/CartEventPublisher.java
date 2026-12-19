package com.deepcommerce.cart.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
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

    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;

    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        try {
            outboxWriter.enqueue("cart", aggregateId, eventType, objectMapper.writeValueAsString(payload), "cart.events");
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalArgumentException("Cannot serialize event payload", failure);
        }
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
