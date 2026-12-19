package com.deepcommerce.payment;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.*;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration Test for payment-service with real MySQL + RabbitMQ (Testcontainers)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
@org.springframework.context.annotation.Import(PaymentOrderFixtures.class)
@org.springframework.test.context.TestPropertySource(properties = "ce.payment.legacy-http.enabled=true")
class PaymentIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    // Install once before any payment exists. DDL during relay updates can deadlock in MySQL.
    @org.junit.jupiter.api.BeforeAll
    static void prepareEventConstraint(@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc) {
        jdbc.execute("CREATE TABLE payment_test_releases AS SELECT release_id FROM outbox_events WHERE 1=0");
        jdbc.execute("ALTER TABLE payment_test_releases ADD PRIMARY KEY (release_id)");
        jdbc.update("INSERT INTO payment_test_releases VALUES (?)", "release-A");
        jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT payment_test_release_fk
                FOREIGN KEY (release_id) REFERENCES payment_test_releases(release_id)
                """);
    }

    @Test
    void shouldCreatePaymentAndQueryByPaymentNo() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = PaymentOrderFixtures.headers(idempotencyKey);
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
        ResponseEntity<Map> getResponse = restTemplate.exchange(
            "/api/v1/payments/by-payment-no/" + paymentNo, HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> getData = (Map<String, Object>) getResponse.getBody().get("data");
        assertThat(getData.get("paymentNo")).isEqualTo(paymentNo);
    }

    @Test
    void shouldPreauthorizeAndCancel() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = PaymentOrderFixtures.headers(idempotencyKey);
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

        // A different principal cannot revoke a known payment.
        var denied = PaymentOrderFixtures.headers(idempotencyKey);
        denied.setBearerAuth(PaymentOrderFixtures.OTHER);
        String path = "/api/v1/payments/by-payment-no/" + paymentNo + "/cancel-preauth";
        var beforeCancel = counts();
        assertThat(restTemplate.postForEntity(path, new HttpEntity<>(denied), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(counts()).isEqualTo(beforeCancel);

        // Cancel preauth
        ResponseEntity<Map> cancelResponse = restTemplate.postForEntity(
            "/api/v1/payments/by-payment-no/" + paymentNo + "/cancel-preauth", new HttpEntity<>(headers), Map.class);

        assertThat(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> cancelData = (Map<String, Object>) cancelResponse.getBody().get("data");
        assertThat(cancelData.get("status")).isEqualTo("CLOSED");
        var replay = restTemplate.postForEntity("/api/v1/payments/by-payment-no/" + paymentNo
                + "/cancel-preauth", new HttpEntity<>(headers), Map.class);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map) replay.getBody().get("data")).get("status")).isEqualTo("CLOSED");
        var original = restTemplate.postForEntity("/api/v1/payments/preauthorize", entity, Map.class);
        assertThat(original.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(original.getBody().get("data")).isEqualTo(data);
        assertThat(jdbc.queryForObject("SELECT status FROM payments WHERE payment_no=?", String.class, paymentNo))
                .isEqualTo("CLOSED");
        assertThat(counts()).containsExactly(beforeCancel.get(0), beforeCancel.get(1) + 1, beforeCancel.get(2) + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE aggregate_id=? "
                + "AND event_type IN ('payment.preauthorized.v1','payment.preauth.cancelled.v1')",
                Integer.class, paymentNo)).isEqualTo(2);
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void rejectsAnonymousForgedAndExpiredCommandsBeforePersistence() throws Exception {
        String key = UUID.randomUUID().toString();
        var request = intent("ORD001", 100, "ALIPAY");
        var headers = PaymentOrderFixtures.headers(key);
        var before = counts();
        // HttpURLConnection cannot read a streamed POST response with a 401 challenge.
        var anonymous = HttpRequest.newBuilder(java.net.URI.create(restTemplate.getRootUri() + "/api/v1/payments"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(new com.fasterxml.jackson.databind.ObjectMapper()
                        .writeValueAsString(request))).build();
        var response = HttpClient.newHttpClient().send(anonymous, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("UNAUTHENTICATED", "traceId");
        headers.remove("Idempotency-Key");
        assertThat(send("", headers, request).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        headers.set("Idempotency-Key", key);
        assertThat(send("", headers, intent("ORD001", 101, "ALIPAY")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send("", headers, intent("EXPIRED", 100, "ALIPAY")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(send("", headers, Map.of("orderNo", "ORD001", "orderId", 41, "amount", 100,
                "currency", "CNY", "method", "ALIPAY")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        headers.set("X-CE-Tenant-Id", "tenant-a");
        assertThat(send("", headers, request).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(counts()).isEqualTo(before);
    }

    @Test
    void unknownAndMismatchedChannelConfirmationsCannotAuthorize() {
        var before = counts();
        var headers = PaymentOrderFixtures.headers(UUID.randomUUID().toString());
        assertThat(send("/preauthorize", headers, intent("UNKNOWN-PSP", 200, "CREDIT_CARD")).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(send("/preauthorize", headers, intent("WRONG-PSP", 200, "CREDIT_CARD")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(counts()).isEqualTo(before);
    }

    @Test
    void sameCommandIsSerializedAndOwnedByTheOriginalPrincipal() throws Exception {
        var before = counts();
        var headers = PaymentOrderFixtures.headers(UUID.randomUUID().toString());
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        var numbers = new java.util.HashSet<String>();
        try {
            var responses = new java.util.ArrayList<java.util.concurrent.Future<ResponseEntity<Map>>>();
            for (int i = 0; i < 8; i++) {
                responses.add(pool.submit(() -> {
                    start.await();
                    return send("", headers, intent("ORD001", 100, "ALIPAY"));
                }));
            }
            start.countDown();
            for (var response : responses) {
                var actual = response.get(45, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(actual.getStatusCode()).isEqualTo(HttpStatus.OK);
                numbers.add((String) ((Map) actual.getBody().get("data")).get("paymentNo"));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(numbers).hasSize(1);
        String number = numbers.iterator().next();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payments p JOIN payment_order_commands c ON c.payment_no=p.payment_no
                JOIN outbox_events e ON e.aggregate_id=p.payment_no AND e.aggregate_type='payment'
                WHERE p.payment_no=? AND p.order_id=41 AND p.order_no='ORD001' AND p.status='CREATED'
                AND p.payment_method='ALIPAY' AND p.amount=100.00 AND p.currency='CNY'
                AND c.quote_id='quote-41' AND c.order_id=p.order_id AND c.response_status='PENDING'
                AND c.command_key=p.idempotency_key AND c.tenant_id='Tenant-A' AND c.merchant_id='merchant-A'
                AND e.tenant_id=c.tenant_id AND e.release_id=c.release_id AND e.event_type='payment.created.v1'
                """, Integer.class, number)).isEqualTo(1);
        var after = counts();
        assertThat(after).containsExactly(before.get(0) + 1, before.get(1) + 1, before.get(2) + 1);
        assertThat(send("", headers, intent("ROLLBACK", 100, "ALIPAY")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        headers.setBearerAuth(PaymentOrderFixtures.OTHER);
        assertThat(restTemplate.exchange("/api/v1/payments/by-payment-no/" + number,
                HttpMethod.GET, new HttpEntity<>(headers), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(counts()).isEqualTo(after);
    }

    @Test
    void rejectedPaymentEventRollsBackTheEntireCommandAndAllowsRetry() {
        var headers = PaymentOrderFixtures.headers(UUID.randomUUID().toString());
        var before = counts();
        assertThat(send("", headers, intent("ROLLBACK", 100, "ALIPAY")).getStatusCode())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(counts()).isEqualTo(before);
        jdbc.update("INSERT INTO payment_test_releases VALUES (?)", "release-retry");
        assertThat(send("", headers, intent("ROLLBACK", 100, "ALIPAY")).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(counts()).containsExactly(before.get(0) + 1, before.get(1) + 1, before.get(2) + 1);
    }

    private java.util.List<Integer> counts() {
        return java.util.List.of(
                jdbc.queryForObject("SELECT COUNT(*) FROM payments", Integer.class),
                jdbc.queryForObject("SELECT COUNT(*) FROM payment_order_commands", Integer.class),
                jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class));
    }

    private ResponseEntity<Map> send(String suffix, HttpHeaders headers, Map<String, Object> body) {
        return restTemplate.postForEntity("/api/v1/payments" + suffix, new HttpEntity<>(body, headers), Map.class);
    }

    private Map<String, Object> intent(String number, int amount, String method) {
        return Map.of("orderNo", number, "currency", "CNY", "amount", amount, "method", method);
    }
}
