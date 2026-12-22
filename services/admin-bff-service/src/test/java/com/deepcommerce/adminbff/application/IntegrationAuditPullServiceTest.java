package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class IntegrationAuditPullServiceTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void skipsPullWhenTokenIsNotConfigured() {
        AuditLogRepository repository = mock(AuditLogRepository.class);
        AuditService auditService = mock(AuditService.class);
        IntegrationAuditPullService service = new IntegrationAuditPullService(repository, auditService);
        ReflectionTestUtils.setField(service, "integrationUrl", "http://127.0.0.1:1");
        ReflectionTestUtils.setField(service, "internalToken", "");
        assertEquals(0, service.pullNow());
        verifyNoInteractions(repository, auditService);
    }

    @Test
    void disabledPullDoesNotCallRuntime() {
        AuditLogRepository repository = mock(AuditLogRepository.class);
        AuditService auditService = mock(AuditService.class);
        IntegrationAuditPullService service = new IntegrationAuditPullService(repository, auditService);
        ReflectionTestUtils.setField(service, "pullEnabled", false);
        ReflectionTestUtils.setField(service, "internalToken", "token");
        assertEquals(0, service.pullNow());
        verifyNoInteractions(repository, auditService);
    }

    @Test
    void pullsTypedEventsIntoUnifiedAuditLedgerAndDeduplicates() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/integrations/audit-events", exchange -> {
            assertEquals("test-token", exchange.getRequestHeaders().getFirst("X-Internal-Service-Token"));
            String body = "{\"code\":\"200\",\"message\":\"success\",\"data\":[{"
                + "\"id\":7,\"tenantId\":\"maison-a\",\"workspaceId\":\"maison-cartier\","
                + "\"operator\":\"integrator-user\",\"action\":\"OMS_SWITCH\","
                + "\"entityType\":\"CONNECTOR_BINDING\",\"entityId\":\"oms-baison-canary\","
                + "\"result\":\"SUCCESS\",\"traceId\":\"trace-7\","
                + "\"afterSnapshot\":\"to=oms-baison-canary\",\"requestPath\":\"integration-runtime:OMS_SWITCH\""
                + "}]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        AuditLogRepository repository = mock(AuditLogRepository.class);
        when(repository.existsByEntityTypeAndEntityIdAndActionAndTraceIdAndTenantId(
                "CONNECTOR_BINDING", "oms-baison-canary", "OMS_SWITCH", "trace-7", "maison-a"))
                .thenReturn(false);
        AuditService auditService = mock(AuditService.class);
        IntegrationAuditPullService service = new IntegrationAuditPullService(repository, auditService);
        ReflectionTestUtils.setField(service, "integrationUrl",
                "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(service, "internalToken", "test-token");
        ReflectionTestUtils.setField(service, "timeoutMs", 1500L);

        assertEquals(1, service.pullNow());
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService, times(1)).record(captor.capture());
        AuditLog row = captor.getValue();
        assertEquals("CONNECTOR_BINDING", row.getEntityType());
        assertEquals("oms-baison-canary", row.getEntityId());
        assertEquals("OMS_SWITCH", row.getAction());
        assertEquals("maison-a", row.getTenantId());
        assertEquals("maison-cartier", row.getWorkspaceId());
        assertEquals("trace-7", row.getTraceId());
        assertEquals("integrator-user", row.getOperator());
        assertEquals("SUCCESS", row.getResult());

        // If the ledger already contains the event, the pull skips duplicate inserts.
        when(repository.existsByEntityTypeAndEntityIdAndActionAndTraceIdAndTenantId(
                "CONNECTOR_BINDING", "oms-baison-canary", "OMS_SWITCH", "trace-7", "maison-a"))
                .thenReturn(true);
        assertEquals(0, service.pullNow());
        verify(auditService, times(1)).record(any());
    }
}
