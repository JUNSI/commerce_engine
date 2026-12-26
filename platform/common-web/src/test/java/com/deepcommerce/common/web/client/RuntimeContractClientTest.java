package com.deepcommerce.common.web.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeContractClientTest {

    private HttpServer server;
    private String baseUrl;

    public record Sample(String id, int count) {
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> respond(exchange, 200,
                "{\"code\":\"200\",\"message\":\"success\",\"data\":[{\"id\":\"a\",\"count\":2}],\"traceId\":\"t-1\",\"timestamp\":1}"));
        server.createContext("/raw", exchange -> respond(exchange, 200, "[{\"id\":\"b\",\"count\":3}]"));
        server.createContext("/conflict", exchange -> respond(exchange, 409,
                "{\"code\":\"CONFLICT\",\"message\":\"duplicate key\",\"traceId\":\"t-2\",\"timestamp\":2}"));
        server.createContext("/unavailable", exchange -> respond(exchange, 503,
                "{\"code\":\"DEPENDENCY_UNAVAILABLE\",\"message\":\"downstream down\",\"traceId\":\"t-3\",\"timestamp\":3}"));
        server.createContext("/invalid-json", exchange -> respond(exchange, 200, "not-json"));
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void decodesDataFromResultEnvelopeIntoTypeReference() {
        List<Sample> result = RuntimeContractClient.get(baseUrl + "/ok", Map.of(), Duration.ofSeconds(2),
                new TypeReference<List<Sample>>() {});
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("a", result.get(0).id());
        assertEquals(2, result.get(0).count());
    }

    @Test
    void decodesUnwrappedResponseIntoClass() {
        List<Sample> result = RuntimeContractClient.get(baseUrl + "/raw", Map.of(), Duration.ofSeconds(2),
                new TypeReference<List<Sample>>() {});
        assertEquals("b", result.get(0).id());
    }

    @Test
    void mapsErrorEnvelopeToTypedException() {
        RuntimeContractClient.RuntimeContractException ex = assertThrows(
                RuntimeContractClient.RuntimeContractException.class,
                () -> RuntimeContractClient.get(baseUrl + "/conflict", Map.of(), Duration.ofSeconds(2), Sample.class));
        assertEquals(409, ex.getStatus());
        assertEquals("CONFLICT", ex.getCode());
        assertEquals("duplicate key", ex.getMessage());
        assertEquals("t-2", ex.getTraceId());
        assertFalse(ex.isRetryable());
    }

    @Test
    void marksServerErrorsAsRetryable() {
        RuntimeContractClient.RuntimeContractException ex = assertThrows(
                RuntimeContractClient.RuntimeContractException.class,
                () -> RuntimeContractClient.get(baseUrl + "/unavailable", Map.of(), Duration.ofSeconds(2), Sample.class));
        assertEquals(503, ex.getStatus());
        assertEquals("DEPENDENCY_UNAVAILABLE", ex.getCode());
        assertTrue(ex.isRetryable());
    }

    @Test
    void mapsInvalidJsonToContractError() {
        RuntimeContractClient.RuntimeContractException ex = assertThrows(
                RuntimeContractClient.RuntimeContractException.class,
                () -> RuntimeContractClient.get(baseUrl + "/invalid-json", Map.of(), Duration.ofSeconds(2), Sample.class));
        assertEquals(502, ex.getStatus());
        assertEquals("INVALID_RESPONSE", ex.getCode());
        assertTrue(ex.isRetryable());
    }

    @Test
    void mapsTransportFailureToTypedRetryableError() {
        RuntimeContractClient.RuntimeContractException ex = assertThrows(
                RuntimeContractClient.RuntimeContractException.class,
                () -> RuntimeContractClient.get("http://127.0.0.1:1/never", Map.of(), Duration.ofMillis(200), Sample.class));
        assertEquals(0, ex.getStatus());
        assertEquals("INTERNAL_TRANSPORT_ERROR", ex.getCode());
        assertTrue(ex.isRetryable());
    }
}
