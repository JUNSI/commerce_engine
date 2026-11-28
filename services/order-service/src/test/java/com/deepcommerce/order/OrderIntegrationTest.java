package com.deepcommerce.order;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration Test for order-service with real MySQL + RabbitMQ (Testcontainers)
 */
class OrderIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void shouldCreateAndRetrieveOrder() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Channel", "WEB");

        Map<String, Object> request = Map.of(
            "customerId", 1,
            "amount", 100.00,
            "currency", "CNY",
            "items", java.util.List.of()
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);

        // Create order
        ResponseEntity<Map> createResponse = restTemplate.postForEntity(
            "/api/v1/orders", entity, Map.class);

        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createResponse.getBody()).isNotNull();
        Map<String, Object> data = (Map<String, Object>) createResponse.getBody().get("data");
        assertThat(data.get("status")).isEqualTo("DRAFT");
        String orderNo = (String) data.get("orderNo");

        // Retrieve order by orderNo
        ResponseEntity<Map> getResponse = restTemplate.getForEntity(
            "/api/v1/orders/by-order-no/" + orderNo, Map.class);

        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> getData = (Map<String, Object>) getResponse.getBody().get("data");
        assertThat(getData.get("orderNo")).isEqualTo(orderNo);
        assertThat(getData.get("status")).isEqualTo("DRAFT");
    }

    @Test
    void shouldEnforceIdempotency() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Channel", "WEB");

        Map<String, Object> request = Map.of(
            "customerId", 1,
            "amount", 200.00,
            "currency", "CNY",
            "items", java.util.List.of()
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);

        // First request
        ResponseEntity<Map> response1 = restTemplate.postForEntity(
            "/api/v1/orders", entity, Map.class);
        assertThat(response1.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String orderNo1 = (String) ((Map) response1.getBody().get("data")).get("orderNo");

        // Second request with same idempotency key
        ResponseEntity<Map> response2 = restTemplate.postForEntity(
            "/api/v1/orders", entity, Map.class);
        assertThat(response2.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String orderNo2 = (String) ((Map) response2.getBody().get("data")).get("orderNo");

        assertThat(orderNo1).isEqualTo(orderNo2);
    }
}
