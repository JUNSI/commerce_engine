package com.deepcommerce.apps.commerce.notification;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OrderNotificationServiceTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private TransactionScope scope() {
        return TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("entity-a").build();
    }

    private Order order() {
        Order order = new Order();
        order.setOrderNo("ORD-NOTIFY-1");
        order.setNotificationChannel("EMAIL");
        order.setNotificationRecipient("customer@example.invalid");
        order.setNotificationLocale("en-US");
        return order;
    }

    private OrderNotificationService service(boolean enabled, String url) {
        OrderNotificationService service = new OrderNotificationService(new ObjectMapper(), new MockEnvironment());
        ReflectionTestUtils.setField(service, "enabled", enabled);
        ReflectionTestUtils.setField(service, "managementUrl", url);
        ReflectionTestUtils.setField(service, "hmacSecret", "local-test-hmac-secret-at-least-32-bytes");
        ReflectionTestUtils.setField(service, "issuer", "ce-test");
        ReflectionTestUtils.setField(service, "audience", "management-api");
        ReflectionTestUtils.setField(service, "roles", "integrator");
        ReflectionTestUtils.setField(service, "scope", "notification:write");
        ReflectionTestUtils.setField(service, "timeoutMs", 2000L);
        return service;
    }

    @Test
    void disabledByDefaultSkipsDispatchEvenWithRecipient() {
        OrderNotificationService service = service(false, "http://127.0.0.1:1");
        assertDoesNotThrow(() -> service.dispatchAfterCommit(scope(), order(), "ACCEPTED", "s", "c"));
        assertFalse(service.isEnabled());
        assertFalse(TransactionSynchronizationManager.isSynchronizationActive());
    }

    @Test
    void neverFabricatesRecipientWhenOrderLacksNotificationContext() {
        AtomicInteger calls = new AtomicInteger();
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/notifications/send", exchange -> {
                calls.incrementAndGet();
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            server.start();
            OrderNotificationService service = service(true, "http://127.0.0.1:" + server.getAddress().getPort());
            Order noRecipient = order();
            noRecipient.setNotificationRecipient(null);
            service.dispatchAfterCommit(scope(), noRecipient, "ACCEPTED", "s", "c");
            Order noChannel = order();
            noChannel.setNotificationChannel(" ");
            service.dispatchAfterCommit(scope(), noChannel, "ACCEPTED", "s", "c");
            assertEquals(0, calls.get());
        } catch (Exception e) {
            fail(e);
        }
    }

    @Test
    void dispatchesOnlyAfterCommitWithServiceTokenAndNeverThrows() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        StringBuilder captured = new StringBuilder();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/notifications/send", exchange -> {
            calls.incrementAndGet();
            captured.append("AUTH=").append(exchange.getRequestHeaders().getFirst("Authorization")).append('\n');
            captured.append("BODY=").append(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"code\":\"200\",\"data\":{\"notificationNo\":\"NTF-TEST-1\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        OrderNotificationService service = service(true, "http://127.0.0.1:" + server.getAddress().getPort());

        TransactionSynchronizationManager.initSynchronization();
        service.dispatchAfterCommit(scope(), order(), "ACCEPTED", "Order accepted", "Order ORD-NOTIFY-1 accepted");
        assertEquals(0, calls.get(), "notification must not dispatch before commit");
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        assertEquals(1, calls.get());
        assertTrue(captured.toString().contains("AUTH=Bearer "));
        assertTrue(captured.toString().contains("\"templateCode\":\"ORDER_ACCEPTED\""));
        assertTrue(captured.toString().contains("\"referenceNo\":\"ORD-NOTIFY-1\""));
        assertTrue(captured.toString().contains("\"channel\":\"EMAIL\""));

        // fail-soft: unreachable management runtime never propagates to the business transaction
        OrderNotificationService broken = service(true, "http://127.0.0.1:1");
        assertDoesNotThrow(() -> broken.dispatchAfterCommit(scope(), order(), "ACCEPTED", "s", "c"));
    }
}
