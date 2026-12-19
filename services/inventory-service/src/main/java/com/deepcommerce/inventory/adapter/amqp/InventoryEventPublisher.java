package com.deepcommerce.inventory.adapter.amqp;

import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Inventory domain event publisher using the Outbox pattern.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryEventPublisher {

    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;

    private void saveEvent(String eventType, String aggregateId, Map<String, Object> payload) {
        try {
            outboxWriter.enqueue("inventory", aggregateId, eventType, objectMapper.writeValueAsString(payload), "inventory.events");
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalArgumentException("Cannot serialize event payload", failure);
        }
        log.debug("Outbox event saved: type={} aggregateId={}", eventType, aggregateId);
    }

    public void publishStockCreated(String sku, String warehouseCode, int availableQty) {
        log.info("Publishing inventory.stock.created for sku {}", sku);
        saveEvent("inventory.stock.created.v1", sku, Map.of(
                "sku", sku,
                "warehouseCode", warehouseCode,
                "availableQty", availableQty,
                "traceId", TraceContext.getOrCreate()
        ));
    }

    public void publishStockReserved(String sku, String reservationNo, int quantity, String orderId) {
        log.info("Publishing inventory.reserved for sku {} reservation {}", sku, reservationNo);
        java.util.Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("sku", sku);
        payload.put("reservationNo", reservationNo);
        payload.put("quantity", quantity);
        payload.put("orderId", orderId);
        saveEvent("inventory.reserved.v1", reservationNo, payload);
    }

    public void publishStockReleased(String sku, String reservationNo, int quantity, String reason) {
        log.info("Publishing inventory.released for sku {} reservation {}", sku, reservationNo);
        saveEvent("inventory.released.v1", reservationNo, Map.of(
                "sku", sku,
                "reservationNo", reservationNo,
                "quantity", quantity,
                "reason", reason
        ));
    }

    public void publishStockConverted(String sku, String reservationNo, int quantity) {
        log.info("Publishing inventory.converted for sku {} reservation {}", sku, reservationNo);
        saveEvent("inventory.converted.v1", reservationNo, Map.of(
                "sku", sku,
                "reservationNo", reservationNo,
                "quantity", quantity
        ));
    }

    public void publishStockDeducted(String sku, int quantity) {
        log.info("Publishing inventory.deducted for sku {}", sku);
        saveEvent("inventory.deducted.v1", sku, Map.of(
                "sku", sku,
                "quantity", quantity
        ));
    }

    public void publishStockAdjusted(String sku, int delta, String reason, int newQty) {
        log.info("Publishing inventory.adjusted for sku {} delta {}", sku, delta);
        saveEvent("inventory.adjusted.v1", sku, Map.of(
                "sku", sku,
                "delta", delta,
                "reason", reason,
                "newQty", newQty
        ));
    }
}
