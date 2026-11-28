package com.deepcommerce.order;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consumer Contract Test: order-service (consumer) → payment-service (provider)
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "payment-service")
class OrderPaymentPactTest {

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact createPaymentPact(PactDslWithProvider builder) {
        return builder
            .given("payment service is available")
            .uponReceiving("create payment for order")
            .path("/api/v1/payments")
            .method("POST")
            .headers("Content-Type", "application/json")
            .body("{\"orderNo\":\"ORD001\",\"amount\":100.00,\"currency\":\"CNY\",\"method\":\"ALIPAY\"}")
            .willRespondWith()
            .status(200)
            .body("{\"code\":200,\"data\":{\"paymentNo\":\"PMT123\",\"status\":\"PENDING\",\"orderNo\":\"ORD001\"}}")
            .toPact(V4Pact.class);
    }

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact markPaidPact(PactDslWithProvider builder) {
        return builder
            .given("payment exists in pending state")
            .uponReceiving("mark payment as paid")
            .path("/api/v1/payments/by-payment-no/PMT123/mark-paid")
            .method("POST")
            .headers("Content-Type", "application/json")
            .body("{\"thirdPartyTxId\":\"TX001\"}")
            .willRespondWith()
            .status(200)
            .body("{\"code\":200,\"data\":{\"paymentNo\":\"PMT123\",\"status\":\"SUCCESS\"}}")
            .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "createPaymentPact")
    void shouldCreatePaymentViaPact(MockServer mockServer) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(mockServer.getUrl() + "/api/v1/payments"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(
                "{\"orderNo\":\"ORD001\",\"amount\":100.00,\"currency\":\"CNY\",\"method\":\"ALIPAY\"}"))
            .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("PMT123");
        assertThat(response.body()).contains("PENDING");
    }

    @Test
    @PactTestFor(pactMethod = "markPaidPact")
    void shouldMarkPaymentPaidViaPact(MockServer mockServer) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(mockServer.getUrl() + "/api/v1/payments/by-payment-no/PMT123/mark-paid"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"thirdPartyTxId\":\"TX001\"}"))
            .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("SUCCESS");
    }
}
