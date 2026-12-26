package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.apps.integration.connector.ConnectorOperationEventRepository;
import com.deepcommerce.apps.integration.connector.MaisonConnectorBinding;
import com.deepcommerce.apps.integration.connector.MaisonConnectorBindingRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SpokeOperationsServiceTest {

    private HttpServer server;
    private int port;
    private SpokeOperationsService service;
    private SpokeReadinessService readiness;
    private SpokeTelemetry telemetry;
    private MaisonConnectorBindingRepository bindingRepository;
    private ConnectorOperationEventRepository operationEventRepository;

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty("TEST_OPS_TOKEN", "ops-secret-token");
        telemetry = new SpokeTelemetry();
        readiness = new SpokeReadinessService();
        setSpoke("oms", "live", "env:TEST_OPS_TOKEN", true);
        setSpoke("crm", "live", "env:TEST_OPS_TOKEN", true);
        setSpoke("carrier", "live", "env:TEST_OPS_TOKEN", true);
        SpokeHttpTransport transport = new SpokeHttpTransport(readiness,
            new SpokeGate(readiness), telemetry, new StandardEnvironment(), new ObjectMapper());
        ReflectionTestUtils.setField(transport, "defaultTimeoutMs", 800L);
        ReflectionTestUtils.setField(transport, "maxRetries", 0);

        bindingRepository = mock(MaisonConnectorBindingRepository.class);
        operationEventRepository = mock(ConnectorOperationEventRepository.class);
        MaisonConnectorBinding binding = new MaisonConnectorBinding();
        binding.setTenantId("maison-a");
        binding.setMaisonId("maison-a");
        binding.setConnectorType("oms");
        binding.setConnectorId("oms-baison");
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));

        service = new SpokeOperationsService(transport, readiness);
        ReflectionTestUtils.setField(service, "bindingRepository", bindingRepository);
        ReflectionTestUtils.setField(service, "operationEventRepository", operationEventRepository);
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/oms/orders/handoff", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] response = ("{\"status\":\"ACCEPTED\",\"omsOrderNo\":\"OMS-1\",\"echo\":" + body.length() + "}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(response); }
        });
        server.createContext("/crm/identity/verify", exchange -> {
            byte[] response = "{\"verified\":true,\"identityId\":\"CRM-1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(response); }
        });
        server.createContext("/carrier/tracking/", exchange -> {
            byte[] response = "{\"trackingNo\":\"SF-1\",\"status\":\"IN_TRANSIT\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(response); }
        });
        server.start();
        setEndpoint("oms", "http://127.0.0.1:" + port + "/oms");
        setEndpoint("crm", "http://127.0.0.1:" + port + "/crm");
        setEndpoint("carrier", "http://127.0.0.1:" + port + "/carrier");

        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").build());
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        TransactionScopeContext.clear();
        System.clearProperty("TEST_OPS_TOKEN");
    }

    private void setSpoke(String key, String mode, String credentialRef, boolean wired) {
        ReflectionTestUtils.setField(readiness, key + "Mode", mode);
        ReflectionTestUtils.setField(readiness, key + "Endpoint", "");
        ReflectionTestUtils.setField(readiness, key + "CredentialRef", credentialRef);
        ReflectionTestUtils.setField(readiness, key + "TransportWired", wired);
    }

    private void setEndpoint(String key, String endpoint) {
        ReflectionTestUtils.setField(readiness, key + "Endpoint", endpoint);
    }

    @Test
    void omsHandoffUsesLiveTransportAndScope() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderNo", "ORD-1");
        body.put("currency", "CNY");
        body.put("items", List.of(Map.of("sku", "RING-001", "quantity", 1)));
        body.put("customization", Map.of("engraving", "A&B"));
        Map<String, Object> result = service.omsHandoff(body, "idem-ord-1");
        assertEquals("ACCEPTED", result.get("status"));
        assertEquals(false, result.get("simulated"));
        assertEquals("SPOKE_HTTP:oms", result.get("source"));
        assertEquals("maison-a", result.get("tenantId"));
        verify(operationEventRepository).save(any());
    }

    @Test
    void crmIdentityAndCarrierTrackingUseLiveTransport() {
        Map<String, Object> crm = service.crmIdentityVerify(Map.of("customerId", "CUST-1"), "idem-crm");
        assertEquals(true, crm.get("verified"));
        assertEquals("CRM-1", crm.get("identityId"));
        Map<String, Object> tracking = service.carrierTracking("SF-1");
        assertEquals("IN_TRANSIT", tracking.get("status"));
    }

    @Test
    void liveUnconfiguredFailsClosedAndSimulatedIsExplicitlyLabeled() {
        setSpoke("oms", "simulated", "", false);
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        DcException denied = assertThrows(DcException.class,
            () -> service.omsHandoff(Map.of("orderNo", "ORD-1", "items", List.of(Map.of("sku", "RING-001"))), null));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, denied.getErrorCode());

        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        Map<String, Object> simulated = service.omsHandoff(
            Map.of("orderNo", "ORD-1", "items", List.of(Map.of("sku", "RING-001"))), null);
        assertEquals(true, simulated.get("simulated"));
        assertEquals("SIMULATED", simulated.get("status"));
    }

    @Test
    void groupWorkspaceIsRejected() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").build());
        DcException error = assertThrows(DcException.class,
            () -> service.omsStatus("ORD-1"));
        assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
    }
}
