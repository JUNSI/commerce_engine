package com.deepcommerce.platform.jwt;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdentityVerificationHttpClientTest {
    private static final String AUTHORIZATION = "Bearer synthetic-verifier-fixture";

    @Test
    void stopsWaitingForTheBodyAfterHeadersAndPartOfTheBodyArrive() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sent = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        server.createContext("/verify", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 16);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                sent.countDown();
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var client = new IdentityVerificationHttpClient();
            assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> assertTrue(client.verify(endpoint(server, "/verify"), AUTHORIZATION).isEmpty()));
            assertEquals(0, sent.getCount(), "The server must have sent headers and a partial body");
            assertEquals(1, release.getCount(), "The client must finish before the server resumes");
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Test
    void doesNotBufferMoreThanTheMaximumBody() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int cap = 64 * 1024;
        for (int size : new int[]{cap, cap + 1}) {
            server.createContext("/response-" + size, exchange -> {
                try (exchange) {
                    exchange.sendResponseHeaders(200, size);
                    exchange.getResponseBody().write(new byte[size]);
                }
            });
        }
        server.start();
        try {
            var client = new IdentityVerificationHttpClient();
            var exact = client.verify(endpoint(server, "/response-" + cap), AUTHORIZATION).orElseThrow();
            assertEquals(200, exact.status());
            assertEquals(cap, exact.body().length);
            assertTrue(client.verify(endpoint(server, "/response-" + (cap + 1)), AUTHORIZATION).isEmpty());
        } finally {
            server.stop(0);
        }
    }

    private static URI endpoint(HttpServer server, String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }
}
