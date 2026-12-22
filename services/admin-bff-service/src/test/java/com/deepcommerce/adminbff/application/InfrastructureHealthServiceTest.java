package com.deepcommerce.adminbff.application;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class InfrastructureHealthServiceTest {

    private InfrastructureHealthService service;
    private JdbcTemplate jdbcTemplate;
    private StringRedisTemplate redisTemplate;
    private ObjectProvider<RabbitTemplate> rabbitProvider;

    @SuppressWarnings("unchecked")
    private void setUpBase() {
        jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        rabbitProvider = mock(ObjectProvider.class);
        when(rabbitProvider.getIfAvailable()).thenReturn(null);
        redisTemplate = mock(StringRedisTemplate.class);
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RedisConnection redisConnection = mock(RedisConnection.class);
        when(redisTemplate.getConnectionFactory()).thenReturn(connectionFactory);
        when(connectionFactory.getConnection()).thenReturn(redisConnection);
        when(redisConnection.ping()).thenReturn("PONG");
    }

    @AfterEach
    void cleanup() {
        if (service != null) {
            service.shutdown();
        }
    }

    private WebClient.Builder builder(org.springframework.web.reactive.function.client.ExchangeFunction fn) {
        return WebClient.builder().exchangeFunction(fn);
    }

    private ClientResponse okUp() {
        return ClientResponse.create(HttpStatus.OK)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{\"status\":\"UP\"}")
                .build();
    }

    private ClientResponse notFound() {
        return ClientResponse.create(HttpStatus.NOT_FOUND)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{\"error\":\"not found\"}")
                .build();
    }

    @Test
    void probesAreParallelCachedAndStructured() {
        setUpBase();
        AtomicInteger calls = new AtomicInteger();
        WebClient.Builder builder = builder(request -> {
            calls.incrementAndGet();
            return Mono.just(okUp());
        });
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, builder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 500L);
        ReflectionTestUtils.setField(service, "overallTimeoutMs", 2000L);
        ReflectionTestUtils.setField(service, "cacheTtlMs", 60000L);
        ReflectionTestUtils.setField(service, "selfServiceUrl", "http://localhost:8104");
        ReflectionTestUtils.setField(service, "probeLegacyServices", true);

        Map<String, Object> first = service.probeAll();
        int callsAfterFirst = calls.get();
        assertTrue(callsAfterFirst > 40, "expected all service probes to run, got " + callsAfterFirst);

        Map<String, Object> second = service.probeAll();
        assertEquals(callsAfterFirst, calls.get(), "second call within TTL must be served from cache");
        assertEquals(first.keySet(), second.keySet());

        Map<?, ?> db = (Map<?, ?>) second.get("database");
        assertEquals("UP", db.get("status"));
        assertEquals("jdbc", db.get("source"));
        assertEquals("CONNECTED", db.get("reason"));
        assertNotNull(db.get("checkedAt"));
        assertNotNull(db.get("responseTimeMs"));
        assertNotNull(db.get("latencyMs"));

        Map<?, ?> redis = (Map<?, ?>) second.get("redis");
        assertEquals("UP", redis.get("status"));
        assertEquals("redis", redis.get("source"));

        Map<?, ?> rabbit = (Map<?, ?>) second.get("rabbitmq");
        assertEquals("DISABLED", rabbit.get("status"));
        assertEquals("NOT_CONFIGURED", rabbit.get("reason"));

        Map<?, ?> orderService = (Map<?, ?>) second.get("order-service");
        assertEquals("UP", orderService.get("status"));
        assertEquals("http-actuator", orderService.get("source"));
        assertEquals("ACTUATOR_UP", orderService.get("reason"));
        assertNotNull(orderService.get("checkedAt"));
    }

    @Test
    void defaultProbeCoversActiveRuntimesAndSkipsLegacyServices() {
        setUpBase();
        WebClient.Builder builder = builder(request -> Mono.just(okUp()));
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, builder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 300L);
        ReflectionTestUtils.setField(service, "overallTimeoutMs", 1500L);
        ReflectionTestUtils.setField(service, "selfServiceUrl", "http://localhost:8104");

        Map<String, Object> snapshot = service.probeAll();

        assertTrue(snapshot.containsKey("database"));
        assertTrue(snapshot.containsKey("admin-bff-service"));
        assertTrue(snapshot.containsKey("commerce-runtime"));
        assertTrue(snapshot.containsKey("payment-runtime"));
        assertTrue(snapshot.containsKey("integration-runtime"));
        assertTrue(snapshot.containsKey("management-runtime"));
        assertFalse(snapshot.containsKey("order-service"));
        assertFalse(snapshot.containsKey("bff-web-service"));
    }

    @Test
    void selfProbeIsActuallyProbedAndFailureIsDown() {
        setUpBase();
        WebClient.Builder builder = builder(request -> {
            if (request.url().toString().contains("localhost:8104")) {
                return Mono.error(new ConnectException("Connection refused"));
            }
            return Mono.just(okUp());
        });
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, builder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 300L);
        ReflectionTestUtils.setField(service, "overallTimeoutMs", 1500L);
        ReflectionTestUtils.setField(service, "cacheTtlMs", 1000L);
        ReflectionTestUtils.setField(service, "selfServiceUrl", "http://localhost:8104");

        Map<String, Object> self = service.probeServiceByName("admin-bff-service");
        assertEquals("DOWN", self.get("status"));
        assertEquals("CONNECTION_REFUSED", self.get("reason"));
        assertEquals("http-actuator", self.get("source"));
    }

    @Test
    void rootProbeFailureIsMarkedDownNotEmptyUp() {
        setUpBase();
        WebClient.Builder failingBuilder = builder(request -> {
            String url = request.url().toString();
            if (url.endsWith("/actuator/health")) {
                return Mono.just(notFound());
            }
            return Mono.error(new ConnectException("Connection refused"));
        });
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, failingBuilder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 300L);

        Map<String, Object> down = service.probeService("http://svc:9999", "svc");
        assertEquals("DOWN", down.get("status"));
        assertEquals("http-root", down.get("source"));
        assertEquals("ROOT_PROBE_FAILED", down.get("reason"));
    }

    @Test
    void rootFallbackReachableIsUpWithStructuredSource() {
        setUpBase();
        WebClient.Builder rootOkBuilder = builder(request -> {
            String url = request.url().toString();
            if (url.endsWith("/actuator/health")) {
                return Mono.just(notFound());
            }
            return Mono.just(ClientResponse.create(HttpStatus.OK).build());
        });
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, rootOkBuilder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 300L);

        Map<String, Object> up = service.probeService("http://svc:9999", "svc");
        assertEquals("UP", up.get("status"));
        assertEquals("http-root", up.get("source"));
        assertEquals("ROOT_REACHABLE", up.get("reason"));
        assertNotNull(up.get("checkedAt"));
    }

    @Test
    void overallTimeoutBoundsSlowProbes() {
        setUpBase();
        WebClient.Builder slowBuilder = builder(request -> Mono.never());
        service = new InfrastructureHealthService(jdbcTemplate, rabbitProvider, redisTemplate, slowBuilder);
        ReflectionTestUtils.setField(service, "probeTimeoutMs", 5000L);
        ReflectionTestUtils.setField(service, "overallTimeoutMs", 150L);
        ReflectionTestUtils.setField(service, "selfServiceUrl", "http://localhost:8104");
        ReflectionTestUtils.setField(service, "probeLegacyServices", true);

        long start = System.currentTimeMillis();
        Map<String, Object> snapshot = service.probeAll();
        long elapsed = System.currentTimeMillis() - start;
        assertTrue(elapsed < 1500, "probeAll must respect overall timeout, took " + elapsed + "ms");
        Map<?, ?> order = (Map<?, ?>) snapshot.get("order-service");
        assertEquals("DOWN", order.get("status"));
        assertEquals("PROBE_TIMEOUT", order.get("reason"));
        assertNotNull(order.get("checkedAt"));
    }
}
