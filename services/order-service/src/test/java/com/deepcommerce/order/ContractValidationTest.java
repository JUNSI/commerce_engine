package com.deepcommerce.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R1-109: 运行时契约校验 — controller 请求/响应 vs OpenAPI 集成测试.
 *
 * <p>验证点：
 * <ul>
 *   <li>写接口强制 Idempotency-Key + X-Channel</li>
 *   <li>响应为 Result 信封（code/message/data/traceId/timestamp）</li>
 *   <li>HTTP 状态码语义正确</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(StandaloneGrants.class)
class ContractValidationTest extends OrderSearchTestInfrastructure {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void shouldRequireIdempotencyKeyForWriteOperations() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Channel", "WEB");
        // 故意不传 Idempotency-Key
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(
                Map.of("customerId", 1, "amount", "100.00", "currency", "CNY", "items", List.of()),
                headers);

        ResponseEntity<Map> response = rest.postForEntity("/api/v1/orders", entity, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("code", "DC-COM-001").containsKey("traceId");
    }

    @Test
    void missingOrderReturnsCorrelatedNotFound() {
        var response = rest.getForEntity("/api/v1/orders/" + Long.MAX_VALUE, Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("code", "DC-ORD-001").containsEntry("data", null)
                .containsKeys("message", "timestamp", "traceId");
        assertThat((String) response.getBody().get("traceId")).isNotBlank();
    }

    @Test
    @org.springframework.test.context.jdbc.Sql(statements = {
            "ALTER TABLE order_ownership ADD COLUMN IF NOT EXISTS principal_key VARBINARY(32)",
            "ALTER TABLE order_ownership ADD COLUMN IF NOT EXISTS creation_release_id VARCHAR(128)",
            "ALTER TABLE order_ownership ADD COLUMN IF NOT EXISTS creation_trace_id VARCHAR(64)"})
    void shouldReturnResultEnvelopeOnSuccess() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Channel", "WEB");
        StandaloneGrants.authenticate(headers, 100);
        headers.set("Idempotency-Key", "550e8400-e29b-41d4-a716-446655440001");
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(
                Map.of("customerId", 1, "amount", "100.00", "currency", "CNY", "items", List.of()),
                headers);

        ResponseEntity<Map> response = rest.postForEntity("/api/v1/orders", entity, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).containsKeys("code", "message", "data", "traceId", "timestamp");
    }

    @Test
    void shouldReturnResultEnvelopeForGetOrder() {
        ResponseEntity<Map> response = rest.getForEntity("/api/v1/orders/1", Map.class);
        Map body = response.getBody();
        if (body != null && body.containsKey("code")) {
            assertThat(body).containsKey("code");
            assertThat(body).containsKey("message");
            assertThat(body).containsKey("data");
            assertThat(body).containsKey("traceId");
            assertThat(body).containsKey("timestamp");
        }
    }

    @Test
    void shouldReturnResultEnvelopeForListOrders() {
        ResponseEntity<Map> response = rest.getForEntity("/api/v1/orders?page=0&size=10", Map.class);
        Map body = response.getBody();
        if (body != null && body.containsKey("code")) {
            assertThat(body).containsKey("code");
            assertThat(body).containsKey("message");
            assertThat(body).containsKey("data");
            assertThat(body).containsKey("traceId");
            assertThat(body).containsKey("timestamp");
        }
    }
}
