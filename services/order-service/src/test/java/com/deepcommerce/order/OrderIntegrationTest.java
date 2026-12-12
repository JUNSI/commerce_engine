package com.deepcommerce.order;

import com.deepcommerce.proto.order.GetOrderRequest;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.stub.MetadataUtils;
import net.devh.boot.grpc.server.event.GrpcServerStartedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Legacy Order HTTP regression through real MySQL, RabbitMQ and Elasticsearch.
 */
@Import(OrderIntegrationTest.CutoverGrpc.class)
class OrderIntegrationTest extends LegacyOrderRuntimeFixture {
    @Autowired private CutoverGrpc cutoverGrpc;

    @DynamicPropertySource
    static void configureCutoverGrpc(DynamicPropertyRegistry registry) {
        var grpcPort = Integer.getInteger("ce.test.checkout.grpc-port");
        if (grpcPort != null) {
            registry.add("grpc.server.port", () -> grpcPort);
            registry.add("grpc.server.address", () -> "127.0.0.1");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CutoverGrpc {
        private int port;

        @EventListener
        void bound(GrpcServerStartedEvent event) {
            port = event.getPort();
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbc;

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
        assertThat(data.get("channel")).isEqualTo("WEB");
        String orderNo = (String) data.get("orderNo");
        assertThat(orderNo).isNotBlank();
        var id = data.get("id");
        assertThat(id).isNotNull();

        ResponseEntity<Map> getResponse = restTemplate.getForEntity(
            "/api/v1/orders/{id}", Map.class, id);

        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResponse.getBody()).isNotNull();
        Map<String, Object> getData = (Map<String, Object>) getResponse.getBody().get("data");
        assertThat(getData.get("id")).isEqualTo(id);
        assertThat(getData.get("orderNo")).isEqualTo(orderNo);
        assertThat(getData.get("status")).isEqualTo("DRAFT");
        assertThat(getData.get("channel")).isEqualTo("WEB");
        assertThat(jdbc.queryForObject("SELECT channel FROM orders WHERE order_no=?", String.class, orderNo))
                .isEqualTo("WEB");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events "
                        + "WHERE aggregate_id=? AND tenant_id=? AND release_id=? AND channel=?",
                Integer.class, orderNo, FIXTURE_TENANT, FIXTURE_RELEASE, "WEB")).isEqualTo(1);
    }

    @Test
    void shouldEnforceIdempotency() throws Exception {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Channel", "WEB");
        String fixtureBearerFile = System.getProperty("ce.test.checkout.bearer-file");
        if (fixtureBearerFile != null) {
            headers.set(HttpHeaders.AUTHORIZATION, Files.readString(Path.of(fixtureBearerFile)).strip());
        }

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
        if (fixtureBearerFile != null) {
            verifyCutoverReads(headers, orderNo1);
        }
    }

    private void verifyCutoverReads(HttpHeaders headers, String orderNumber) throws InterruptedException {
        var http = restTemplate.exchange("/api/v1/orders/{id}", HttpMethod.GET, new HttpEntity<>(headers), Map.class, orderNumber);
        assertThat(http.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) http.getBody().get("data")).get("orderNo")).isEqualTo(orderNumber);

        assertThat(cutoverGrpc.port).isPositive();
        var channel = ManagedChannelBuilder.forAddress("127.0.0.1", cutoverGrpc.port).usePlaintext().build();
        try {
            var metadata = new Metadata();
            metadata.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER),
                    headers.getFirst(HttpHeaders.AUTHORIZATION));
            var client = OrderServiceGrpc.newBlockingStub(channel).withDeadlineAfter(8, TimeUnit.SECONDS)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
            var response = client.getOrder(GetOrderRequest.newBuilder().setOrderId(orderNumber).build());
            assertThat(response.getOrderNumber()).isEqualTo(orderNumber);
            assertThat(response.getTotalAmount()).isEqualTo("19.99");
            assertThat(response.getItemsCount()).isOne();
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Idempotency-Key", "X-Channel"})
    void shouldRejectMissingOrderHeaderBeforeWrite(String missingHeader) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.set("X-Channel", "WEB");
        headers.remove(missingHeader);
        var request = new HttpEntity<>(Map.of(
                "customerId", 1, "amount", 100.00, "currency", "CNY", "items", java.util.List.of()), headers);
        var ordersBefore = jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class);
        var outboxBefore = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Long.class);

        var response = restTemplate.postForEntity("/api/v1/orders", request, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("code")).isEqualTo("400");
        assertThat(response.getBody().get("message")).isInstanceOf(String.class).asString().contains(missingHeader);
        assertThat(response.getBody().get("timestamp")).isInstanceOf(Number.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class)).isEqualTo(ordersBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Long.class)).isEqualTo(outboxBefore);
    }
}
