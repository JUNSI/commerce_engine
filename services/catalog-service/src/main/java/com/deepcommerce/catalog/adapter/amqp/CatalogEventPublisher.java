package com.deepcommerce.catalog.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Catalog domain event publisher using the Outbox pattern.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @SneakyThrows
    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("catalog");
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.writeValueAsString(payload));
        event.setDestination("catalog.events");
        outboxRepository.save(event);
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishProductCreated(String sku, String name, String category, BigDecimal price) {
        log.info("Publishing catalog.product.created for sku {}", sku);
        saveEvent("catalog.product.created.v1", sku, Map.of(
                "sku", sku,
                "name", name,
                "category", category,
                "price", price,
                "traceId", TraceContext.getOrCreate()
        ));
    }

    public void publishProductUpdated(String sku, String name, String status) {
        log.info("Publishing catalog.product.updated for sku {}", sku);
        saveEvent("catalog.product.updated.v1", sku, Map.of(
                "sku", sku,
                "name", name,
                "status", status
        ));
    }

    public void publishProductDeleted(String sku, Long id) {
        log.info("Publishing catalog.product.deleted for sku {}", sku);
        saveEvent("catalog.product.deleted.v1", sku, Map.of(
                "sku", sku,
                "id", id
        ));
    }

    public void publishCatalogSynced(String spuId, int skuCount) {
        log.info("Publishing catalog.synced for spu {}", spuId);
        saveEvent("catalog.synced.v1", spuId, Map.of(
                "spuId", spuId,
                "skuCount", skuCount
        ));
    }
}
