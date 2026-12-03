package com.deepcommerce.order;

import com.deepcommerce.platform.error.DcErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP regression for the existing legacy Order routes and their Result envelope.
 */
class ContractValidationTest extends LegacyOrderRuntimeFixture {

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
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("code")).isEqualTo("400");
    }

    @Test
    void shouldReturnResultEnvelopeOnSuccess() {
        assertThat(createOrder().get("id")).isInstanceOf(Number.class);
    }

    @Test
    void shouldReturnResultEnvelopeForGetOrder() {
        var created = createOrder();
        var response = rest.getForEntity("/api/v1/orders/{id}", Map.class, created.get("id"));
        var order = requireResult(response, HttpStatus.OK);
        assertThat(order.get("id")).isEqualTo(created.get("id"));
        assertThat(order.get("orderNo")).isEqualTo(created.get("orderNo"));
    }

    @Test
    void shouldReturnNotFoundForMissingOrder() {
        var response = rest.getForEntity("/api/v1/orders/{id}", Map.class, Long.MAX_VALUE);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("code")).isEqualTo(DcErrorCode.ORDER_NOT_FOUND.getCode());
        assertThat(body.get("message")).isEqualTo(DcErrorCode.ORDER_NOT_FOUND.getMessage());
        assertThat(body.get("timestamp")).isInstanceOf(Number.class);
    }

    @Test
    void shouldReturnResultEnvelopeForListOrders() {
        ResponseEntity<Map> response = rest.getForEntity("/api/v1/orders?page=0&size=10", Map.class);
        assertThat(requireResult(response, HttpStatus.OK).get("content")).isInstanceOf(List.class);
    }

    private Map<?, ?> createOrder() {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Channel", "WEB");
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        var request = new HttpEntity<>(
                Map.of("customerId", 1, "amount", "100.00", "currency", "CNY", "items", List.of()), headers);
        return requireResult(rest.postForEntity("/api/v1/orders", request, Map.class), HttpStatus.CREATED);
    }

    private static Map<?, ?> requireResult(ResponseEntity<Map> response, HttpStatus status) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        Map body = response.getBody();
        assertThat(body).isNotNull().containsKeys("data", "traceId");
        assertThat(body.get("traceId")).isInstanceOf(String.class).asString().isNotBlank();
        if (body.containsKey("code")) {
            assertThat(body).containsKey("message");
            assertThat(body).containsKey("timestamp");
        }
        assertThat(body.get("data")).isInstanceOf(Map.class);
        return (Map<?, ?>) body.get("data");
    }
}
