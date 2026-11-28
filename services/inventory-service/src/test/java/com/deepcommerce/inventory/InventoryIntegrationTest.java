package com.deepcommerce.inventory;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration Test for inventory-service with real MySQL + RabbitMQ (Testcontainers)
 */
class InventoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void shouldCreateStockAndReserve() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);

        // Create stock
        Map<String, Object> stockRequest = Map.of(
            "sku", "SKU_E2E_001",
            "warehouseCode", "WH01",
            "availableQty", 100
        );

        HttpEntity<Map<String, Object>> stockEntity = new HttpEntity<>(stockRequest, headers);
        ResponseEntity<Map> stockResponse = restTemplate.postForEntity(
            "/api/v1/inventory/stocks", stockEntity, Map.class);

        assertThat(stockResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> stockData = (Map<String, Object>) stockResponse.getBody().get("data");
        assertThat(stockData.get("sku")).isEqualTo("SKU_E2E_001");
        assertThat(stockData.get("availableQty")).isEqualTo(100);

        // Reserve
        Map<String, Object> reserveRequest = Map.of(
            "sku", "SKU_E2E_001",
            "quantity", 10,
            "source", "WEB",
            "orderId", "ORD001",
            "expireMinutes", 30
        );

        HttpEntity<Map<String, Object>> reserveEntity = new HttpEntity<>(reserveRequest, headers);
        ResponseEntity<Map> reserveResponse = restTemplate.postForEntity(
            "/api/v1/inventory/reserve", reserveEntity, Map.class);

        assertThat(reserveResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> reserveData = (Map<String, Object>) reserveResponse.getBody().get("data");
        assertThat(reserveData.get("status")).isEqualTo("ACTIVE");
        assertThat(reserveData.get("quantity")).isEqualTo(10);
    }

    @Test
    void shouldQueryAvailability() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
            "/api/v1/inventory/availability?skuIds=SKU001,SKU002", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
    }
}
