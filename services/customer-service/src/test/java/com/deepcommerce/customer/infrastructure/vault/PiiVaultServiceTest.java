package com.deepcommerce.customer.infrastructure.vault;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PiiVaultServiceTest {

    private HttpServer server;
    private final Map<String, String> kv = new ConcurrentHashMap<>();
    private final AtomicInteger requests = new AtomicInteger();

    private PiiVaultService startMockVault(String expectedToken) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/secret/data/commerce/pii/", exchange -> handle(exchange, expectedToken));
        server.start();
        PiiVaultService service = new PiiVaultService();
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "vaultAddr", "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(service, "vaultToken", expectedToken);
        ReflectionTestUtils.setField(service, "kvPrefix", "secret/data/commerce/pii");
        ReflectionTestUtils.setField(service, "timeoutSeconds", 3L);
        return service;
    }

    private void handle(HttpExchange exchange, String expectedToken) throws IOException {
        requests.incrementAndGet();
        if (!expectedToken.equals(exchange.getRequestHeaders().getFirst("X-Vault-Token"))) {
            respond(exchange, 403, "{\"errors\":[\"permission denied\"]}");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String id = path.substring(path.lastIndexOf('/') + 1);
        String method = exchange.getRequestMethod();
        if ("POST".equals(method)) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            // Very small extraction for the mock: locate the value field.
            int marker = body.indexOf("\"value\":\"");
            if (marker < 0) {
                respond(exchange, 400, "{}");
                return;
            }
            int start = marker + "\"value\":\"".length();
            int end = body.indexOf('"', start);
            kv.put(id, body.substring(start, end));
            respond(exchange, 200, "{\"data\":{\"version\":1}}");
        } else if ("GET".equals(method)) {
            String value = kv.get(id);
            if (value == null) {
                respond(exchange, 404, "{\"errors\":[]}");
            } else {
                respond(exchange, 200, "{\"data\":{\"data\":{\"value\":\"" + value + "\"}}}");
            }
        } else if ("DELETE".equals(method)) {
            kv.remove(id);
            respond(exchange, 204, "");
        } else {
            respond(exchange, 405, "");
        }
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
        if (status != 204) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void storesRetrievesAndDeletesThroughVaultHttpApi() throws Exception {
        PiiVaultService service = startMockVault("test-vault-token");
        String ref = service.store("encrypted-pii-value");
        assertTrue(ref.startsWith("vault://pii/"));
        assertTrue(requests.get() >= 1);

        String vaultId = ref.substring("vault://pii/".length());
        assertTrue(kv.containsKey(vaultId));
        assertEquals("encrypted-pii-value", service.retrieve(ref));

        service.delete(ref);
        assertNull(service.retrieve(ref));
    }

    @Test
    void failsClosedWhenVaultEnabledWithoutToken() {
        PiiVaultService service = new PiiVaultService();
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "vaultAddr", "http://127.0.0.1:1");
        ReflectionTestUtils.setField(service, "vaultToken", "");
        assertThrows(IllegalStateException.class, () -> service.store("x"));
    }

    @Test
    void usesInMemoryFallbackOnlyWhenDisabled() {
        PiiVaultService service = new PiiVaultService();
        ReflectionTestUtils.setField(service, "enabled", false);
        String ref = service.store("local-value");
        assertEquals("local-value", service.retrieve(ref));
        service.delete(ref);
        assertNull(service.retrieve(ref));
    }
}
