package com.deepcommerce.apps.management.notification;

import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R2.4 notification three-state gate: disabled / enabled-unconfigured / enabled-configured.
 * Runs against the real management schema (idempotent migrations on H2).
 */
@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-api")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:notification_module_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "ce.notification.enabled=true",
    "ce.notification.endpoint=https://notification-provider.example.invalid/api/send",
    "ce.outbox.relay.enabled=false"
})
class NotificationServiceTest {

    @Autowired NotificationService notificationService;
    @Autowired NotificationRecordRepository notificationRecordRepository;

    @BeforeEach
    void clean() {
        notificationRecordRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private NotificationService.SendRequest request() {
        NotificationService.SendRequest request = new NotificationService.SendRequest();
        request.setChannel("email");
        request.setRecipient("ops@example.invalid");
        request.setSubject("Order risk review required");
        request.setContent("Order ORD-1 is pending risk review.");
        request.setReferenceNo("ORD-1");
        return request;
    }

    @Test
    void disabledModuleRejectsSendExplicitly() {
        ReflectionTestUtils.setField(notificationService, "enabled", false);
        try {
            DcException error = assertThrows(DcException.class, () -> notificationService.send(request()));
            assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
            assertTrue(error.getMessage().contains("notification module disabled"));
            assertEquals(0, notificationRecordRepository.count());
        } finally {
            ReflectionTestUtils.setField(notificationService, "enabled", true);
        }
    }

    @Test
    void enabledWithoutProviderEndpointFailsClosed() {
        ReflectionTestUtils.setField(notificationService, "endpoint", "");
        try {
            DcException error = assertThrows(DcException.class, () -> notificationService.send(request()));
            assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
            assertTrue(error.getMessage().contains("ce.notification.endpoint"));
            assertEquals(0, notificationRecordRepository.count());
        } finally {
            ReflectionTestUtils.setField(notificationService, "endpoint",
                "https://notification-provider.example.invalid/api/send");
        }
    }

    @Test
    void enabledAndConfiguredRecordsPendingOnlyAndPagesByTenant() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        Map<String, Object> view = notificationService.send(request());

        assertEquals("PENDING", view.get("status"));
        assertNotNull(view.get("notificationNo"));
        assertEquals("EMAIL", view.get("channel"));
        assertEquals("maison-a", view.get("tenantId"));
        assertNull(view.get("providerReference"));
        NotificationRecord saved = notificationRecordRepository.findAll().get(0);
        assertEquals("PENDING", saved.getStatus());
        assertNull(saved.getProviderReference());

        PageResult<Map<String, Object>> page = notificationService.page(0, 10);
        assertEquals(1, page.getTotal());
        assertEquals("PENDING", page.getData().get(0).get("status"));

        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-b").maisonId("maison-b").build());
        assertEquals(0, notificationService.page(0, 10).getTotal());
    }

    @Test
    void sendRequiresChannelAndRecipient() {
        NotificationService.SendRequest invalid = new NotificationService.SendRequest();
        invalid.setChannel("email");
        DcException error = assertThrows(DcException.class, () -> notificationService.send(invalid));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
        assertEquals(0, notificationRecordRepository.count());
    }
}
