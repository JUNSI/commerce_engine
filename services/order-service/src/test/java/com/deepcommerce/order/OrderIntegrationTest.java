package com.deepcommerce.order;

import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Legacy Order HTTP regression through real MySQL, RabbitMQ and Elasticsearch.
 */
@TestPropertySource(properties = {
        "ce.migrations.enabled=true",
        "ce.migrations.owner=order-service",
        "grpc.server.port=-1"
})
@Import(OrderIntegrationTest.SyntheticOutboxFacts.class)
class OrderIntegrationTest extends AbstractIntegrationTest {
    private static final String FIXTURE_TENANT = "synthetic-order-tenant";
    private static final String FIXTURE_RELEASE = "synthetic-order-release";
    @Container
    private static final GenericContainer<?> elasticsearch = new GenericContainer<>("elasticsearch:8.11.0")
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("node.store.allow_mmap", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));

    @DynamicPropertySource
    static void configureSearch(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris",
                () -> "http://" + elasticsearch.getHost() + ":" + elasticsearch.getMappedPort(9200));
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class SyntheticOutboxFacts {
        @Bean
        OutboxCreationFactsProvider orderTestFacts(OrderRepository orders) {
            return (aggregate, orderNo) -> {
                if (!"order".equals(aggregate)) {
                    throw new IllegalArgumentException("Order fixture received a different aggregate type");
                }
                var order = orders.findByOrderNo(orderNo).orElseThrow();
                return new OutboxCreationFacts(FIXTURE_TENANT, "order-service", order.getVersion(),
                        TraceContext.getOrCreate(), FIXTURE_RELEASE, null, order.getChannel(), null, null);
            };
        }
    }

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
