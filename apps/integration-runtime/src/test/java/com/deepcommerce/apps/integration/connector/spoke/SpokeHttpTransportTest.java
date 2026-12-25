package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SpokeHttpTransportTest {

    private HttpServer server;
    private int port;
    private SpokeHttpTransport transport;
    private SpokeTelemetry telemetry;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> seenAuth = new AtomicReference<>();
    private final AtomicReference<String> seenIdempotency = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty("TEST_SPOKE_TOKEN", "mock-secret-token");
        telemetry = new SpokeTelemetry();
        SpokeReadinessService readiness = new SpokeReadinessService();
        ReflectionTestUtils.setField(readiness, "omsMode", "live");
        ReflectionTestUtils.setField(readiness, "omsEndpoint", "");
        ReflectionTestUtils.setField(readiness, "omsCredentialRef", "env:TEST_SPOKE_TOKEN");
        ReflectionTestUtils.setField(readiness, "omsTransportWired", true);
        transport = new SpokeHttpTransport(readiness, new SpokeGate(readiness), telemetry,
            new StandardEnvironment(), new ObjectMapper());
        ReflectionTestUtils.setField(transport, "auditForwarder", null);
        ReflectionTestUtils.setField(transport, "defaultTimeoutMs", 800L);
        ReflectionTestUtils.setField(transport, "maxRetries", 1);
        ReflectionTestUtils.setField(transport, "failureThreshold", 2);
        ReflectionTestUtils.setField(transport, "circuitOpenSeconds", 30L);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/health", exchange -> {
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        server.createContext("/retry", exchange -> {
            calls.incrementAndGet();
            seenIdempotency.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            boolean first = calls.get() == 1;
            byte[] body = (first ? "{\"error\":\"temporary\"}" : "{\"status\":\"OK\"}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(first ? 503 : 200, body.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        server.createContext("/unauthorized", exchange -> {
            byte[] body = "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, body.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        ReflectionTestUtils.setField(readiness, "omsEndpoint", "http://127.0.0.1:" + port);
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        System.clearProperty("TEST_SPOKE_TOKEN");
    }

    @Test
    void liveCallResolvesCredentialAndReturnsJson() {
        SpokeReadinessService readiness = (SpokeReadinessService) ReflectionTestUtils.getField(transport, "readinessService");
        ReflectionTestUtils.setField(readiness, "omsEndpoint", "http://127.0.0.1:" + port);
        Map<String, Object> result = transport.call("oms", "GET", "/health", null, Map.of(), null);
        assertEquals("UP", result.get("status"));
        assertEquals("Bearer mock-secret-token", seenAuth.get());
        assertTrue(telemetry.snapshot().stream()
            .filter(row -> "oms".equals(row.get("key")))
            .anyMatch(row -> ((Number) row.get("successCount")).longValue() == 1L));
    }

    @Test
    void idempotentPostRetriesTransient5xxAndKeepsSameIdempotencyKey() {
        Map<String, Object> result = transport.call("oms", "POST", "/retry", Map.of("x", 1),
            Map.of(), "idem-1");
        assertEquals("OK", result.get("status"));
        assertEquals(2, calls.get());
        assertEquals("idem-1", seenIdempotency.get());
        Map<String, Object> omsTelemetry = telemetry.snapshot().stream()
            .filter(row -> "oms".equals(row.get("key"))).findFirst().orElseThrow();
        assertEquals(true, omsTelemetry.get("observed"));
        assertEquals(1L, ((Number) omsTelemetry.get("retryCount")).longValue());
    }

    @Test
    void non2xxFailsClosedAndRecordsFailure() {
        DcException error = assertThrows(DcException.class,
            () -> transport.call("oms", "GET", "/unauthorized", null, Map.of(), null));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        Map<String, Object> omsTelemetry = telemetry.snapshot().stream()
            .filter(row -> "oms".equals(row.get("key"))).findFirst().orElseThrow();
        assertEquals(1L, ((Number) omsTelemetry.get("failureCount")).longValue());
        assertEquals(401, omsTelemetry.get("lastStatus"));
    }

    @Test
    void repeatedFailuresOpenCircuitAndRefuseFurtherCalls() {
        assertThrows(DcException.class, () -> transport.call("oms", "GET", "/unauthorized", null, Map.of(), null));
        assertThrows(DcException.class, () -> transport.call("oms", "GET", "/unauthorized", null, Map.of(), null));
        DcException open = assertThrows(DcException.class,
            () -> transport.call("oms", "GET", "/unauthorized", null, Map.of(), null));
        assertTrue(open.getMessage().contains("circuit"), open.getMessage());
        Map<String, Object> omsTelemetry = telemetry.snapshot().stream()
            .filter(row -> "oms".equals(row.get("key"))).findFirst().orElseThrow();
        assertEquals(true, omsTelemetry.get("circuitOpen"));
    }

    @Test
    void liveUnwiredFailsClosedBeforeAnyNetworkCall() {
        SpokeReadinessService readiness = (SpokeReadinessService) ReflectionTestUtils.getField(transport, "readinessService");
        ReflectionTestUtils.setField(readiness, "omsTransportWired", false);
        DcException error = assertThrows(DcException.class,
            () -> transport.call("oms", "GET", "/health", null, Map.of(), null));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("transport"));
    }

    @Test
    void simulatedModeCannotInvokeRealTransport() {
        SpokeReadinessService readiness = (SpokeReadinessService) ReflectionTestUtils.getField(transport, "readinessService");
        ReflectionTestUtils.setField(readiness, "omsMode", "simulated");
        DcException error = assertThrows(DcException.class,
            () -> transport.call("oms", "GET", "/health", null, Map.of(), null));
        assertEquals(DcErrorCode.CONFLICT, error.getErrorCode());
    }
}
