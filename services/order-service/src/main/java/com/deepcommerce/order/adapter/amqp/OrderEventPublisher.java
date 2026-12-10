package com.deepcommerce.order.adapter.amqp;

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
 * Order domain event publisher using the Outbox pattern.
 * Events are written to the outbox_events table and relayed asynchronously
 * by {@link com.deepcommerce.platform.outbox.OutboxRelayPoller}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("order");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(payload));
        event.setDestination("order.events");
        outboxRepository.save(event);
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishOrderCreated(String orderNo) {
        log.info("Publishing order.created for {}", orderNo);
        saveEvent("order.created.v1", orderNo, Map.of("orderNo", orderNo, "traceId", TraceContext.getOrCreate()));
    }

    public void publishOrderConfirmed(String orderNo) {
        log.info("Publishing order.confirmed for {}", orderNo);
        saveEvent("order.confirmed.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderCancelled(String orderNo, String reason) {
        log.info("Publishing order.cancelled for {} reason {}", orderNo, reason);
        saveEvent("order.cancelled.v1", orderNo, Map.of("orderNo", orderNo, "reason", reason));
    }

    public void publishOrderRiskReleased(String orderNo) {
        log.info("Publishing order.risk.released for {}", orderNo);
        saveEvent("order.risk.released.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderRiskReview(String orderNo) {
        log.info("Publishing order.risk.review for {}", orderNo);
        saveEvent("order.risk.review.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderPaid(String orderNo) {
        log.info("Publishing order.paid for {}", orderNo);
        saveEvent("order.paid.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderAllocated(String orderNo) {
        log.info("Publishing order.allocated for {}", orderNo);
        saveEvent("order.allocated.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderShipped(String orderNo, String trackingNo) {
        log.info("Publishing order.shipped for {}", orderNo);
        saveEvent("order.shipped.v1", orderNo, Map.of("orderNo", orderNo, "trackingNo", trackingNo));
    }

    public void publishOrderDelivered(String orderNo) {
        log.info("Publishing order.delivered for {}", orderNo);
        saveEvent("order.delivered.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderCompleted(String orderNo) {
        log.info("Publishing order.completed for {}", orderNo);
        saveEvent("order.completed.v1", orderNo, Map.of("orderNo", orderNo));
    }

    public void publishOrderReshipCreated(String reshipOrderNo, String originalOrderNo, String reason) {
        log.info("Publishing order.reship.created for {} original {}", reshipOrderNo, originalOrderNo);
        saveEvent("order.reship.created.v1", reshipOrderNo, Map.of(
                "reshipOrderNo", reshipOrderNo,
                "originalOrderNo", originalOrderNo,
                "reason", reason != null ? reason : ""));
    }
}
