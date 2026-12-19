package com.deepcommerce.payment;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.*;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration Test for payment-service with real MySQL + RabbitMQ (Testcontainers)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class PaymentIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void shouldCreatePaymentAndQueryByPaymentNo() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);

        Map<String, Object> request = Map.of(
            "orderNo", "ORD001",
            "amount", 100.00,
            "currency", "CNY",
            "method", "ALIPAY"
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);

        // Create payment
        ResponseEntity<Map> createResponse = restTemplate.postForEntity(
            "/api/v1/payments", entity, Map.class);

        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(createResponse.getBody()).isNotNull();
        Map<String, Object> data = (Map<String, Object>) createResponse.getBody().get("data");
        assertThat(data.get("status")).isEqualTo("PENDING");
        String paymentNo = (String) data.get("paymentNo");

        // Query by paymentNo
        ResponseEntity<Map> getResponse = restTemplate.getForEntity(
            "/api/v1/payments/by-payment-no/" + paymentNo, Map.class);

        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> getData = (Map<String, Object>) getResponse.getBody().get("data");
        assertThat(getData.get("paymentNo")).isEqualTo(paymentNo);
    }

    @Test
    void shouldPreauthorizeAndCancel() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);

        Map<String, Object> request = Map.of(
            "orderNo", "ORD002",
            "amount", 200.00,
            "currency", "CNY",
            "method", "CREDIT_CARD"
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);

        // Preauthorize
        ResponseEntity<Map> preauthResponse = restTemplate.postForEntity(
            "/api/v1/payments/preauthorize", entity, Map.class);

        assertThat(preauthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> data = (Map<String, Object>) preauthResponse.getBody().get("data");
        assertThat(data.get("status")).isEqualTo("PREAUTHORIZED");
        String paymentNo = (String) data.get("paymentNo");

        // Cancel preauth
        ResponseEntity<Map> cancelResponse = restTemplate.postForEntity(
            "/api/v1/payments/by-payment-no/" + paymentNo + "/cancel-preauth", null, Map.class);

        assertThat(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> cancelData = (Map<String, Object>) cancelResponse.getBody().get("data");
        assertThat(cancelData.get("status")).isEqualTo("CLOSED");
    }
}
