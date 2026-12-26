package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DtcChannelIdentityClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    private TransactionScope scope() {
        return TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("entity-a").build();
    }

    private DtcChannelIdentityClient client(String url) {
        DtcChannelIdentityClient client = new DtcChannelIdentityClient(new ObjectMapper(), new MockEnvironment());
        ReflectionTestUtils.setField(client, "managementUrl", url);
        ReflectionTestUtils.setField(client, "hmacSecret", "local-test-hmac-secret-at-least-32-bytes");
        ReflectionTestUtils.setField(client, "issuer", "ce-test");
        ReflectionTestUtils.setField(client, "audience", "management-api");
        ReflectionTestUtils.setField(client, "roles", "integrator");
        ReflectionTestUtils.setField(client, "scope", "channel:validate");
        ReflectionTestUtils.setField(client, "timeoutMs", 2000L);
        return client;
    }

    @Test
    void validatesClientAndDeviceWithServiceJwtAndScopeHeaders() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> tenant = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/identity/access/validate", exchange -> {
            calls.incrementAndGet();
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            tenant.set(exchange.getRequestHeaders().getFirst("X-CE-Tenant-Id"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"code\":\"200\",\"data\":{\"allowed\":true,\"clientId\":\"CHC-1\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.createContext("/api/v1/identity/access/devices/validate", exchange -> {
            calls.incrementAndGet();
            byte[] resp = "{\"code\":\"200\",\"data\":{\"allowed\":true,\"deviceId\":\"POS-1\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        DtcChannelIdentityClient client = client("http://127.0.0.1:" + server.getAddress().getPort());

        Map<String, Object> clientResult = client.validateClient(scope(),
            Map.of("clientId", "CHC-1", "clientSecret", "secret", "channel", "RETAIL", "storeCode", "STORE-R-1", "requiredScope", "order:write"));
        assertEquals(Boolean.TRUE, clientResult.get("allowed"));
        assertTrue(auth.get().startsWith("Bearer "));
        assertEquals("maison-a", tenant.get());
        assertTrue(body.get().contains("\"requiredScope\":\"order:write\""));

        Map<String, Object> deviceResult = client.validateDevice(scope(),
            Map.of("deviceId", "POS-1", "certificateFingerprint", "FP-1", "channel", "RETAIL"));
        assertEquals(Boolean.TRUE, deviceResult.get("allowed"));
        assertEquals(2, calls.get());
    }

    @Test
    void mapsRejectionsRateLimitAndUnavailabilityFailClosed() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/identity/access/validate", exchange -> {
            byte[] resp;
            int status;
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (reqBody.contains("quotahit")) {
                status = 429;
                resp = "{\"code\":\"CONFLICT\",\"message\":\"Channel client rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8);
            } else {
                status = 403;
                resp = "{\"code\":\"FORBIDDEN\",\"message\":\"Store STORE-X is outside channel client store scope\"}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        DtcChannelIdentityClient client = client("http://127.0.0.1:" + server.getAddress().getPort());

        DcException forbidden = assertThrows(DcException.class, () -> client.validateClient(scope(),
            Map.of("clientId", "CHC-1", "clientSecret", "secret", "storeCode", "STORE-X")));
        assertEquals(DcErrorCode.FORBIDDEN, forbidden.getErrorCode());
        assertTrue(forbidden.getMessage().contains("Store STORE-X"));

        DcException quota = assertThrows(DcException.class, () -> client.validateClient(scope(),
            Map.of("clientId", "quotahit", "clientSecret", "secret")));
        assertEquals(DcErrorCode.CONFLICT, quota.getErrorCode());
        assertTrue(quota.getMessage().toLowerCase().contains("rate limit"));

        DtcChannelIdentityClient unconfigured = client("");
        DcException unavailable = assertThrows(DcException.class, () -> unconfigured.validateClient(scope(), Map.of()));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, unavailable.getErrorCode());
    }
}
