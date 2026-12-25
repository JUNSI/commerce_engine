package com.deepcommerce.apps.management.notification;

import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-api")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:notification_transport_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "ce.notification.enabled=true",
    "ce.notification.endpoint=http://127.0.0.1:1/placeholder",
    "ce.notification.transport-wired=true",
    "ce.notification.credential-ref=env:TEST_NOTIFICATION_TOKEN",
    "ce.notification.max-retries=1",
    "ce.outbox.relay.enabled=false"
})
class NotificationProviderTransportTest {

    @Autowired NotificationService service;
    @Autowired NotificationRecordRepository recordRepository;
    @Autowired NotificationPreferenceRepository preferenceRepository;

    private HttpServer server;
    private final AtomicBoolean fail = new AtomicBoolean(false);
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> auth = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty("TEST_NOTIFICATION_TOKEN", "notify-secret-token");
        recordRepository.deleteAll();
        preferenceRepository.deleteAll();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/send", exchange -> {
            calls.incrementAndGet();
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String response = fail.get() ? "{\"error\":\"down\"}"
                : "{\"providerReference\":\"NTF-PROV-1\",\"status\":\"accepted\"}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(fail.get() ? 500 : 200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
        });
        server.start();
        ReflectionTestUtils.setField(service, "endpoint",
            "http://127.0.0.1:" + server.getAddress().getPort() + "/send");
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        TransactionScopeContext.clear();
        System.clearProperty("TEST_NOTIFICATION_TOKEN");
    }

    private NotificationService.SendRequest request() {
        NotificationService.SendRequest req = new NotificationService.SendRequest();
        req.setChannel("email");
        req.setRecipient("client@example.invalid");
        req.setSubject("Order {{orderNo}} update");
        req.setContent("Hello {{name}}, your order {{orderNo}} is ready.");
        req.setTemplateCode("ORDER_READY");
        req.setReferenceNo("ORD-1");
        req.setVariables(Map.of("orderNo", "ORD-1", "name", "Alice"));
        return req;
    }

    @Test
    void wiredProviderMarksSentOnlyAfterConfirmationAndRendersTemplate() {
        Map<String, Object> view = service.send(request());
        assertEquals("SENT", view.get("status"));
        assertEquals("NTF-PROV-1", view.get("providerReference"));
        assertEquals("Order ORD-1 update", view.get("subject"));
        assertEquals("Hello Alice, your order ORD-1 is ready.", view.get("content"));
        assertEquals("Bearer notify-secret-token", auth.get());
        assertTrue(body.get().contains("ORDER_READY"));
        assertEquals(1, calls.get());
    }

    @Test
    void providerFailureIsFailedNotSentAndRetryCanRecover() {
        fail.set(true);
        Map<String, Object> failed = service.send(request());
        assertEquals("FAILED", failed.get("status"));
        assertNull(failed.get("providerReference"));
        assertTrue(String.valueOf(failed.get("failureReason")).contains("HTTP 500"));
        assertEquals(2, calls.get()); // one initial + one retry attempt due to max-retries=1

        fail.set(false);
        String no = String.valueOf(failed.get("notificationNo"));
        Map<String, Object> retried = service.retry(no);
        assertEquals("SENT", retried.get("status"));
        assertEquals("NTF-PROV-1", retried.get("providerReference"));
    }

    @Test
    void optedOutRecipientIsRejectedBeforeProviderCall() {
        service.upsertPreference("email", "client@example.invalid", false, "user opted out");
        DcException error = assertThrows(DcException.class, () -> service.send(request()));
        assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
        assertTrue(error.getMessage().contains("opted out"));
        assertEquals(0, calls.get());
    }

    @Test
    void missingCredentialFailsClosedBeforeCreatingRecord() {
        ReflectionTestUtils.setField(service, "credentialRef", "env:MISSING_NOTIFICATION_TOKEN");
        try {
            DcException error = assertThrows(DcException.class, () -> service.send(request()));
            assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
            assertEquals(0, recordRepository.count());
            assertEquals(0, calls.get());
        } finally {
            ReflectionTestUtils.setField(service, "credentialRef", "env:TEST_NOTIFICATION_TOKEN");
        }
    }
}
