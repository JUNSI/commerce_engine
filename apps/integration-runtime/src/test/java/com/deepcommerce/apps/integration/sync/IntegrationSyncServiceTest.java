package com.deepcommerce.apps.integration.sync;

import com.deepcommerce.apps.integration.connector.spoke.InternalServiceTokenIssuer;
import com.deepcommerce.apps.integration.connector.spoke.SpokeHttpTransport;
import com.deepcommerce.apps.integration.masterdata.MasterDataProjection;
import com.deepcommerce.apps.integration.masterdata.MasterDataProjectionRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class IntegrationSyncServiceTest {

    @Mock SpokeHttpTransport transport;
    @Mock MasterDataProjectionRepository projectionRepository;
    @Mock IntegrationSyncCheckpointRepository checkpointRepository;
    @Mock com.deepcommerce.apps.integration.connector.lifecycle.SyncConflictRepository conflictRepository;
    @Mock InternalServiceTokenIssuer tokenIssuer;
    @Mock com.deepcommerce.apps.integration.connector.InventorySellableProjectionRepository inventoryProjectionRepository;

    IntegrationSyncService service;
    TransactionScope scope = TransactionScope.builder()
        .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("SE-1").build();

    @BeforeEach
    void setUp() {
        TransactionScopeContext.set(scope);
        service = new IntegrationSyncService(transport, projectionRepository, checkpointRepository,
            conflictRepository, tokenIssuer, new ObjectMapper());
        ReflectionTestUtils.setField(service, "ocpEnabled", true);
        ReflectionTestUtils.setField(service, "marketplaceEnabled", true);
        ReflectionTestUtils.setField(service, "commerceUrl", "http://127.0.0.1:1");
        when(projectionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(checkpointRepository.findByTenantIdAndMaisonIdAndSyncKey(any(), any(), any()))
            .thenReturn(Optional.empty());
        when(checkpointRepository.save(any())).thenAnswer(inv -> {
            IntegrationSyncCheckpoint cp = inv.getArgument(0);
            cp.setId(1L);
            return cp;
        });
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private Map<String, Object> page(String domain) {
        Map<String, Object> response = new LinkedHashMap<>();
        if ("product".equals(domain)) {
            response.put("items", List.of(
                Map.of("sourceId", "SKU-1", "version", "v2",
                    "payload", Map.of("sku", "SKU-1", "name", "Synced Product")),
                Map.of("sourceId", "SKU-2", "version", "v1",
                    "payload", Map.of("sku", "SKU-2", "name", "Another Product"))));
            response.put("removedSourceIds", List.of("OLD-SKU-01"));
            response.put("snapshotAt", "2026-12-25T08:00:00Z");
            response.put("hasMore", false);
            response.put("nextCursor", "cursor-product-1");
        } else {
            response.put("items", List.of());
            response.put("hasMore", false);
        }
        return response;
    }

    @Test
    void ocpSyncUpsertsProjectionMarksStaleAndPersistsCheckpoint() {
        when(transport.call(eq("ocp"), eq("GET"), contains("/feed?domain="), any(), any(), any()))
            .thenAnswer(inv -> page(extractDomain(inv.getArgument(2))));
        MasterDataProjection old = new MasterDataProjection();
        old.setTenantId("maison-a");
        old.setMaisonId("maison-a");
        old.setDomain("product");
        old.setSourceId("OLD-SKU-01");
        old.setSourceSystem("OCP_BTQ");
        old.setPayloadJson("{}");
        old.setSyncStatus("SYNCED");
        when(projectionRepository.findByTenantIdAndMaisonIdAndDomainAndSourceId(
            "maison-a", "maison-a", "product", "SKU-1")).thenReturn(Optional.empty());
        when(projectionRepository.findByTenantIdAndMaisonIdAndDomainAndSourceId(
            "maison-a", "maison-a", "product", "SKU-2")).thenReturn(Optional.empty());
        when(projectionRepository.findByTenantIdAndMaisonIdAndDomainAndSourceId(
            "maison-a", "maison-a", "product", "OLD-SKU-01")).thenReturn(Optional.of(old));

        Map<String, Object> result = service.runOcpSync(scope, Map.of());
        assertEquals("SUCCESS", result.get("status"));
        assertEquals("OCP_BTQ", result.get("sourceSystem"));
        assertEquals(2, result.get("itemsSynced"));
        assertEquals(1, result.get("staleMarked"));
        assertEquals("2026-12-25T08:00:00Z", result.get("staleBefore"));
        assertEquals("STALE", old.getSyncStatus());

        ArgumentCaptor<MasterDataProjection> saved = ArgumentCaptor.forClass(MasterDataProjection.class);
        verify(projectionRepository, times(3)).save(saved.capture());
        assertTrue(saved.getAllValues().stream()
            .filter(p -> "SKU-1".equals(p.getSourceId()))
            .allMatch(p -> "OCP_BTQ".equals(p.getSourceSystem()) && "v2".equals(p.getEntityVersion())
                && "SYNCED".equals(p.getSyncStatus())));

        ArgumentCaptor<IntegrationSyncCheckpoint> cp = ArgumentCaptor.forClass(IntegrationSyncCheckpoint.class);
        verify(checkpointRepository, atLeastOnce()).save(cp.capture());
        IntegrationSyncCheckpoint savedCp = cp.getAllValues().get(cp.getAllValues().size() - 1);
        assertEquals("ocp", savedCp.getSyncKey());
        assertEquals("SUCCESS", savedCp.getLastStatus());
        assertEquals(2L, savedCp.getItemsSynced());
        assertNotNull(savedCp.getLastSyncedAt());
    }

    @Test
    void omsInventoryFeedSyncProjectsSellableSnapshots() {
        ReflectionTestUtils.setField(service, "omsInventoryEnabled", true);
        ReflectionTestUtils.setField(service, "inventoryProjectionRepository", inventoryProjectionRepository);
        when(transport.call(eq("oms"), eq("GET"), startsWith("/inventory/feed"), any(), any(), any()))
            .thenReturn(Map.of(
                "items", List.of(
                    Map.of("sku", "RING-001", "nodeCode", "SH001", "availableQty", 12, "version", "v2"),
                    Map.of("sku", "NECK-001", "nodeCode", "SH001", "availableQty", 0, "version", "v1")),
                "snapshotAt", "2026-12-26T01:00:00Z"));
        when(inventoryProjectionRepository
            .findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
                any(), any(), any(), any(), any(), any(), any())).thenReturn(Optional.empty());
        when(inventoryProjectionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> result = service.runOmsInventorySync(scope, Map.of());

        assertEquals("SUCCESS", result.get("status"));
        assertEquals("oms-inventory", result.get("syncKey"));
        assertEquals(2, result.get("itemsSynced"));
        ArgumentCaptor<com.deepcommerce.apps.integration.connector.InventorySellableProjection> saved =
            ArgumentCaptor.forClass(com.deepcommerce.apps.integration.connector.InventorySellableProjection.class);
        verify(inventoryProjectionRepository, times(2)).save(saved.capture());
        assertTrue(saved.getAllValues().stream().allMatch(p -> "OMS_FEED".equals(p.getSource())));
        assertTrue(saved.getAllValues().stream().filter(p -> "RING-001".equals(p.getSku()))
            .allMatch(p -> Boolean.TRUE.equals(p.getAvailable()) && p.getQuantity() == 12 && "AVAILABLE".equals(p.getStatus())));
        assertTrue(saved.getAllValues().stream().filter(p -> "NECK-001".equals(p.getSku()))
            .allMatch(p -> Boolean.FALSE.equals(p.getAvailable()) && "OUT_OF_STOCK".equals(p.getStatus())));
    }

    @Test
    void ocpSyncFailureRecordsFailedCheckpointAndRethrows() {
        when(transport.call(eq("ocp"), eq("GET"), anyString(), any(), any(), any()))
            .thenThrow(new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "upstream timeout"));
        DcException error = assertThrows(DcException.class, () -> service.runOcpSync(scope, Map.of()));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        ArgumentCaptor<IntegrationSyncCheckpoint> cp = ArgumentCaptor.forClass(IntegrationSyncCheckpoint.class);
        verify(checkpointRepository, atLeastOnce()).save(cp.capture());
        IntegrationSyncCheckpoint savedCp = cp.getAllValues().get(cp.getAllValues().size() - 1);
        assertEquals("FAILED", savedCp.getLastStatus());
        assertTrue(savedCp.getLastError().contains("upstream timeout"));
        assertNull(savedCp.getLastSyncedAt());
    }

    @Test
    void marketplaceSyncHandsOffReadOnlyOrdersWithServiceJwt() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> tenantHeader = new AtomicReference<>();
        AtomicReference<String> bodySeen = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/orders/marketplace-sync", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            tenantHeader.set(exchange.getRequestHeaders().getFirst("X-CE-Tenant-Id"));
            bodySeen.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"code\":\"200\",\"data\":{\"orderNo\":\"TM-1\",\"created\":true,\"readOnly\":true}}"
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            ReflectionTestUtils.setField(service, "commerceUrl",
                "http://127.0.0.1:" + server.getAddress().getPort());
            when(tokenIssuer.issueBearer("maison-a")).thenReturn("Bearer svc-token");
            when(transport.call(eq("marketplace2"), eq("GET"), eq("/orders"), any(), any(), any()))
                .thenReturn(Map.of("items", List.of(Map.of(
                    "externalOrderId", "TM-1", "orderNo", "TM-1", "channel", "tmall",
                    "status", "PAID", "totalAmount", 1000, "currency", "CNY",
                    "items", List.of(Map.of("sku", "RING-001", "quantity", 1, "unitPrice", 1000)))),
                    "hasMore", false, "nextCursor", "cursor-tm-1"));

            Map<String, Object> result = service.runMarketplaceSync(scope, Map.of());
            assertEquals("SUCCESS", result.get("status"));
            assertEquals(true, result.get("readOnly"));
            assertEquals(1, result.get("created"));
            assertEquals("Bearer svc-token", authHeader.get());
            assertEquals("maison-a", tenantHeader.get());
            assertTrue(bodySeen.get().contains("TM-1"));

            ArgumentCaptor<IntegrationSyncCheckpoint> cp = ArgumentCaptor.forClass(IntegrationSyncCheckpoint.class);
            verify(checkpointRepository, atLeastOnce()).save(cp.capture());
            assertEquals("marketplace2", cp.getValue().getSyncKey());
            assertEquals("SUCCESS", cp.getValue().getLastStatus());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void marketplaceSyncFailsClosedWhenCommerceRejects() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/orders/marketplace-sync", exchange -> {
            byte[] body = "{\"code\":\"FORBIDDEN\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(403, body.length);
            try (var os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();
        try {
            ReflectionTestUtils.setField(service, "commerceUrl",
                "http://127.0.0.1:" + server.getAddress().getPort());
            when(tokenIssuer.issueBearer("maison-a")).thenReturn("Bearer svc-token");
            when(transport.call(eq("marketplace2"), eq("GET"), eq("/orders"), any(), any(), any()))
                .thenReturn(Map.of("items", List.of(Map.of("externalOrderId", "TM-2", "channel", "tmall",
                    "status", "PAID", "totalAmount", 1000, "currency", "CNY")), "hasMore", false));
            DcException error = assertThrows(DcException.class,
                () -> service.runMarketplaceSync(scope, Map.of()));
            assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
            ArgumentCaptor<IntegrationSyncCheckpoint> cp = ArgumentCaptor.forClass(IntegrationSyncCheckpoint.class);
            verify(checkpointRepository, atLeastOnce()).save(cp.capture());
            assertEquals("FAILED", cp.getValue().getLastStatus());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void flagsDisabledFailClosed() {
        ReflectionTestUtils.setField(service, "ocpEnabled", false);
        DcException error = assertThrows(DcException.class, () -> service.runOcpSync(scope, Map.of()));
        assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
        ReflectionTestUtils.setField(service, "marketplaceEnabled", false);
        DcException marketplace = assertThrows(DcException.class,
            () -> service.runMarketplaceSync(scope, Map.of()));
        assertEquals(DcErrorCode.FORBIDDEN, marketplace.getErrorCode());
    }

    private static String extractDomain(String path) {
        int idx = path.indexOf("domain=");
        if (idx < 0) return "";
        String rest = path.substring(idx + 7);
        int amp = rest.indexOf('&');
        return amp >= 0 ? rest.substring(0, amp) : rest;
    }
}
