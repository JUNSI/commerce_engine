package com.deepcommerce.cart.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxWriter;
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
@org.springframework.transaction.annotation.Transactional(
        propagation = org.springframework.transaction.annotation.Propagation.MANDATORY, rollbackFor = Exception.class)
@RequiredArgsConstructor
public class CartEventPublisher {

    private final OutboxWriter outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        outboxRepository.enqueue("cart", aggregateId, eventType, objectMapper.writeValueAsString(payload), "cart.events");
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishCartCreated(String cartNo, String type, String channel, String customerId) {
        log.info("Publishing cart.created for {}", cartNo);
        saveEvent("cart.created.v1", cartNo, Map.of(
                "cartNo", cartNo,
                "type", type,
                "channel", channel,
                "customerId", customerId,
                "traceId", TraceContext.getOrCreate()
        ));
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
