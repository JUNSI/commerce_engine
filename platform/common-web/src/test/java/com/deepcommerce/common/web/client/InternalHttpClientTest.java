package com.deepcommerce.common.web.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class InternalHttpClientTest {

    @Test
    void retriesServerErrorOnceAndPropagatesTraceHeaders() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        StringBuilder traceparent = new StringBuilder();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ping", exchange -> {
            int attempt = attempts.incrementAndGet();
            if (traceparent.length() == 0 && exchange.getRequestHeaders().getFirst("traceparent") != null) {
                traceparent.append(exchange.getRequestHeaders().getFirst("traceparent"));
            }
            if (attempt == 1) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            InternalHttpClient.Response response = InternalHttpClient.get(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/ping",
                Map.of("X-Test", "1"), Duration.ofSeconds(2));
            assertEquals(200, response.status());
            assertEquals("ok", response.body());
            assertEquals(2, attempts.get());
            assertTrue(traceparent.toString().matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01"));
        } finally {
            server.stop(0);
        }
    }
}
