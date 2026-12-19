package com.deepcommerce.inventory;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Standalone StockController and its existing Admin consumer use /api/v1/inventorys.
 * These checks cover the legacy local store, Redis scripts and Outbox only.
 * The separate /api/v1/inventory contract requires scoped OMS facts (P0-24).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class InventoryIntegrationTest extends AbstractIntegrationTest {

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate redisClient;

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
            "/api/v1/inventorys", stockEntity, Map.class);

        assertThat(stockResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> stockData = (Map<String, Object>) stockResponse.getBody().get("data");
        assertThat(stockData.get("skuId")).isEqualTo("SKU_E2E_001");
        assertThat(stockData.get("available")).isEqualTo(100);

        assertThat(stockData.get("warehouseCode")).isEqualTo("WH01");
        assertThat(stockData.get("reserved")).isEqualTo(0);
        assertThat(stockData.get("confirmed")).isEqualTo(0);
        assertThat(redisClient.opsForValue().get("stock:available:SKU_E2E_001")).isEqualTo("100");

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
            "/api/v1/inventorys/reserve", reserveEntity, Map.class);

        assertThat(reserveResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> reserveData = (Map<String, Object>) reserveResponse.getBody().get("data");
        assertThat(reserveData.get("status")).isEqualTo("RESERVED");
        assertThat(reserveData.get("quantity")).isEqualTo(10);
        assertThat(reserveData.get("sku")).isEqualTo("SKU_E2E_001");
        assertThat(reserveData.get("orderId")).isEqualTo("ORD001");
        assertThat(reserveData.get("expireAt")).isNotNull();
        String reservation = (String) reserveData.get("reservationNo");
        assertThat(reservation).isNotBlank();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM stock s
                JOIN reservations r ON r.sku=s.sku_id
                JOIN outbox_events e ON e.aggregate_id=r.reservation_no
                WHERE s.sku_id=? AND s.warehouse_code=? AND s.available=90 AND s.reserved=10
                  AND s.confirmed=0 AND r.reservation_no=? AND r.order_id=? AND r.status='RESERVED'
                  AND r.quantity=10 AND e.aggregate_type='inventory' AND e.event_type='inventory.reserved.v1'
                  AND JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.sku'))=r.sku
                  AND JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.reservationNo'))=r.reservation_no
                  AND JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.orderId'))=r.order_id
                  AND JSON_EXTRACT(e.payload,'$.quantity')=r.quantity
                """, Integer.class, "SKU_E2E_001", "WH01", reservation, "ORD001")).isEqualTo(1);
        assertThat(redisClient.opsForValue().get("stock:available:SKU_E2E_001")).isEqualTo("90");
        assertThat(redisClient.opsForValue().get("stock:reserved:SKU_E2E_001")).isEqualTo("10");
        var availability = restTemplate.getForEntity(
                "/api/v1/inventorys/availability?skuIds=SKU_E2E_001", Map.class);
        assertThat(availability.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(availability.getBody().get("data")).isEqualTo(Map.of("SKU_E2E_001", 90));
    }

    @Test
    void shouldQueryAvailability() {
        // Distinct quantities prove the list binding and both the Redis and DB read paths.
        for (String sku : java.util.List.of("SKU001", "SKU002")) {
            var created = restTemplate.postForEntity("/api/v1/inventorys", Map.of(
                    "sku", sku, "warehouseCode", "WH01", "availableQty", sku.equals("SKU001") ? 7 : 31),
                    Map.class);
            assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        }
        assertThat(redisClient.opsForValue().get("stock:available:SKU001")).isEqualTo("7");
        assertThat(redisClient.delete("stock:available:SKU002")).isTrue();
        ResponseEntity<Map> response = restTemplate.getForEntity(
            "/api/v1/inventorys/availability?skuIds=SKU001,SKU002", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("data")).isEqualTo(Map.of("SKU001", 7, "SKU002", 31));
    }
}
