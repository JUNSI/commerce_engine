package com.deepcommerce.order;

import com.deepcommerce.platform.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration Test for order-service with real MySQL + RabbitMQ (Testcontainers)
 */
// Use the application's gRPC listener. The 2.x starter's port-zero allocator
// calls SocketUtils, which Spring Framework 6 removed.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.annotation.DirtiesContext
@org.springframework.context.annotation.Import(StandaloneGrants.class)
class OrderIntegrationTest extends AbstractIntegrationTest {
    @Container
    static final GenericContainer<?> elasticsearch = new GenericContainer<>("elasticsearch:8.11.0")
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("node.store.allow_mmap", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forStatusCode(200))
            .withStartupTimeout(java.time.Duration.ofMinutes(2));

    @DynamicPropertySource
    static void search(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris",
                () -> "http://" + elasticsearch.getHost() + ":" + elasticsearch.getMappedPort(9200));
    }


    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    // No ALTER TABLE during delivery. The scheduler needs to update the same Outbox rows.
    @org.junit.jupiter.api.BeforeAll
    static void prepareOrderEventConstraint(@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc) {
        jdbc.execute("CREATE TABLE order_test_releases AS SELECT release_id FROM outbox_events WHERE 1=0");
        jdbc.execute("ALTER TABLE order_test_releases ADD PRIMARY KEY (release_id)");
        jdbc.update("INSERT INTO order_test_releases VALUES (?)", "test-release-v1");
        jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT order_test_release_fk
                FOREIGN KEY (release_id) REFERENCES order_test_releases(release_id)
                """);
    }

    @Test
    void shouldCreateAndRetrieveOrder() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Channel", "WEB");

        StandaloneGrants.authenticate(headers, 100);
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
        ResponseEntity<Map> getResponse = read(orderNo, headers);

        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> getData = (Map<String, Object>) getResponse.getBody().get("data");
        assertThat(getData.get("orderNo")).isEqualTo(orderNo);
        assertThat(getData.get("status")).isEqualTo("DRAFT");

        for (HttpHeaders denied : java.util.List.of(StandaloneGrants.otherTenant(),
                StandaloneGrants.otherBuyer(), StandaloneGrants.otherMarket())) {
            var hidden = read(orderNo, denied);
            assertThat(hidden.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(hidden.getBody()).containsEntry("data", null);
        }
        assertThat(read(orderNo, StandaloneGrants.wrongSelection()).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(read(orderNo, new HttpHeaders()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(read(orderNo, headers).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void rollsBackOrderReceiptAndOwnershipWhenOutboxInsertFails() {
        var headers = StandaloneGrants.rollbackBuyer();
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.set("X-Channel", "WEB");
        var request = new HttpEntity<>(Map.of("customerId", 1, "amount", 100, "currency", "CNY",
                "items", java.util.List.of()), headers);
        var before = rowCounts();
        var failure = restTemplate.postForEntity("/api/v1/orders", request, Map.class);
        assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(rowCounts()).isEqualTo(before);

        // Enable the exact same request without changing the grant, key or request digest.
        assertThat(jdbc.update("INSERT INTO order_test_releases VALUES (?)", "test-blocked")).isEqualTo(1);
        var retry = restTemplate.postForEntity("/api/v1/orders", request, Map.class);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var number = (String) ((Map) retry.getBody().get("data")).get("orderNo");
        assertThat(number).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE release_id='test-blocked'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM orders o
                JOIN order_ownership a ON a.order_id=o.id AND a.order_no=o.order_no
                JOIN order_idempotency r ON r.order_id=o.id AND r.order_no=o.order_no
                JOIN outbox_events e ON e.aggregate_id=o.order_no AND e.event_type='order.created.v1'
                WHERE o.order_no=? AND a.creation_release_id=e.release_id
                AND e.release_id='test-blocked' AND e.tenant_id=a.tenant_id AND LENGTH(r.request_hash)>0
                """, Integer.class, number)).isEqualTo(1);
        var committed = rowCounts();
        var replay = restTemplate.postForEntity("/api/v1/orders", request, Map.class);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(((Map) replay.getBody().get("data")).get("orderNo")).isEqualTo(number);
        assertThat(rowCounts()).isEqualTo(committed);
    }

    private Map<String, Object> rowCounts() {
        return jdbc.queryForMap("""
                SELECT (SELECT COUNT(*) FROM orders) AS total_orders,
                       (SELECT COUNT(*) FROM order_idempotency) AS receipts,
                       (SELECT COUNT(*) FROM order_ownership) AS assignments,
                       (SELECT COUNT(*) FROM outbox_events) AS events
                """);
    }

    private ResponseEntity<Map> read(String number, HttpHeaders headers) {
        return restTemplate.exchange("/api/v1/orders/by-order-no/" + number, HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);
    }

    @Test
    void deniesAnonymousAndUnquotedWrites() {
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.set("X-Channel", "WEB");
        var body = Map.of("customerId", 1, "amount", 200, "currency", "CNY", "items", java.util.List.of());
        assertThat(restTemplate.postForEntity("/api/v1/orders", new HttpEntity<>(body, headers), Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        StandaloneGrants.authenticate(headers, 100);
        assertThat(restTemplate.postForEntity("/api/v1/orders", new HttpEntity<>(body, headers), Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void shouldEnforceIdempotency() {
        String idempotencyKey = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);
        headers.set("X-Channel", "WEB");

        StandaloneGrants.authenticate(headers, 200);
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
        assertThat(read(orderNo1, headers).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events
                WHERE aggregate_type='order' AND aggregate_id=? AND event_type='order.created.v1'
                """, Integer.class, orderNo1)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM orders o JOIN order_ownership a ON a.order_id=o.id
                JOIN order_idempotency r ON r.order_id=o.id AND r.order_no=o.order_no
                JOIN outbox_events e ON e.aggregate_id=o.order_no AND e.event_type='order.created.v1'
                WHERE o.order_no=? AND a.tenant_id='Tenant-A' AND e.tenant_id=a.tenant_id
                AND e.source_service='order-service' AND e.biz_key=o.order_no AND e.channel=o.channel
                AND e.aggregate_version=o.version AND e.trace_id=a.creation_trace_id AND LENGTH(e.trace_id)>0
                AND e.release_id=a.creation_release_id AND e.release_id='test-release-v1'
                AND LENGTH(r.request_hash)>0 AND JSON_UNQUOTE(JSON_EXTRACT(e.payload,'$.orderNo'))=o.order_no
                """, Integer.class, orderNo1)).isEqualTo(1);

        assertThat(jdbc.update("UPDATE order_ownership SET principal_key = NULL WHERE order_no = ?", orderNo1))
                .isEqualTo(1);
        assertThat(read(orderNo1, headers).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var orphanReplay = restTemplate.postForEntity("/api/v1/orders", entity, Map.class);
        assertThat(orphanReplay.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership WHERE order_no = ? AND principal_key IS NULL",
                Integer.class, orderNo1)).isEqualTo(1);
    }
}
