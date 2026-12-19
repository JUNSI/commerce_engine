package com.deepcommerce.common.web.audit;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SiemAuditForwarderTest {

    private HttpServer server;
    private SiemAuditForwarder forwarder;

    @AfterEach
    void tearDown() {
        if (forwarder != null) {
            forwarder.shutdown();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void deliversSignedAuditEventToConfiguredEndpoint() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audit", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            signature.set(exchange.getRequestHeaders().getFirst("X-CE-Audit-Signature"));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            latch.countDown();
        });
        server.start();

        forwarder = new SiemAuditForwarder();
        ReflectionTestUtils.setField(forwarder, "siemUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/audit");
        ReflectionTestUtils.setField(forwarder, "siemToken", "siem-token");
        ReflectionTestUtils.setField(forwarder, "siemSecret", "audit-hmac-secret");
        ReflectionTestUtils.setField(forwarder, "source", "commerce-test");
        ReflectionTestUtils.setField(forwarder, "timeoutSeconds", 2L);

        forwarder.emit("maison-a", "svc-1", "HTTP_ACCESS", "HTTP", "GET /api/v1/orders", "ALLOW", "status=200", "trace-1");

        assertTrue(latch.await(3, TimeUnit.SECONDS), "mock SIEM endpoint should receive audit event");
        String json = body.get();
        assertNotNull(json);
        assertTrue(json.contains("\"tenantId\":\"maison-a\""));
        assertTrue(json.contains("\"action\":\"HTTP_ACCESS\""));
        assertTrue(json.contains("\"outcome\":\"ALLOW\""));
        assertEquals("Bearer siem-token", auth.get());
        assertNotNull(signature.get());
        assertEquals(64, signature.get().length());
    }

    @Test
    void logsStructuredEventWithoutEndpoint() {
        forwarder = new SiemAuditForwarder();
        ReflectionTestUtils.setField(forwarder, "siemUrl", "");
        ReflectionTestUtils.setField(forwarder, "source", "test");
        assertDoesNotThrow(() -> forwarder.emit("t1", "a1", "ACTION", "TYPE", "id", "DENY", "detail", "trace"));
    }
}
