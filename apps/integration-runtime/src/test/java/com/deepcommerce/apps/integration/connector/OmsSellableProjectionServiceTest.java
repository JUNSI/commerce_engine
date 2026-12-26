package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class OmsSellableProjectionServiceTest {

    @Mock InventorySellableProjectionRepository repository;
    OmsSellableProjectionService service;
    Map<String, InventorySellableProjection> store = new HashMap<>();
    AtomicLong ids = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        service = new OmsSellableProjectionService(repository, new ObjectMapper());
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "projectionTtlSeconds", 300L);
        lenient().when(repository.findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
            any(), any(), any(), any(), any(), any(), any()))
            .thenAnswer(inv -> {
                String key = inv.getArgument(0) + "|" + inv.getArgument(3) + "|" + inv.getArgument(4)
                    + "|" + inv.getArgument(5) + "|" + inv.getArgument(6);
                return Optional.ofNullable(store.get(key));
            });
        lenient().when(repository.save(any(InventorySellableProjection.class))).thenAnswer(inv -> {
            InventorySellableProjection entity = inv.getArgument(0);
            if (entity.getId() == null) entity.setId(ids.getAndIncrement());
            String key = entity.getTenantId() + "|" + entity.getSellingEntityId() + "|" + entity.getNodeCode()
                + "|" + entity.getChannel() + "|" + entity.getSku();
            store.put(key, entity);
            return entity;
        });
        lenient().doAnswer(inv -> {
            InventorySellableProjection entity = inv.getArgument(0);
            String key = entity.getTenantId() + "|" + entity.getSellingEntityId() + "|" + entity.getNodeCode()
                + "|" + entity.getChannel() + "|" + entity.getSku();
            store.remove(key);
            return null;
        }).when(repository).delete(any(InventorySellableProjection.class));
    }

    private Connector connector(String id, String name, String version) {
        Connector c = new Connector();
        c.setId(id);
        c.setName(name);
        c.setType("oms");
        c.setVersion(version);
        c.setStatus("healthy");
        c.setSimulated(true);
        return c;
    }

    private ConnectorInstance instance(String id) {
        ConnectorInstance i = new ConnectorInstance();
        i.setId(id);
        i.setEnvironment("non-prod");
        i.setEndpoint("sim://" + id);
        i.setStatus("healthy");
        i.setSimulated(true);
        return i;
    }

    @Test
    void mapsDifferentBaisonAndBaozunShapesToSameStandardMeaningWithFullFields() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Map<String, Object> request = Map.of("sku", "RING-001", "quantity", 4, "channel", "web", "nodeCode", "N1");

        Map<String, Object> baison = service.query(scope, connector("oms-baison", "OMS-Baison", "2.1.0"),
            instance("oms-baison-nonprod"), request);
        Map<String, Object> cachedBaison = service.cached(scope, "RING-001", "web", "N1", null);
        Map<String, Object> baozun = service.query(scope, connector("oms-baozun", "OMS-Baozun", "1.8.3"),
            instance("oms-baozun-nonprod"), request);

        assertThat(baison.get("status")).isEqualTo("AVAILABLE");
        assertThat(baozun.get("status")).isEqualTo("AVAILABLE");
        assertThat(baison.get("quantity")).isEqualTo(4);
        assertThat(baozun.get("quantity")).isEqualTo(4);
        assertThat(baison.get("available")).isEqualTo(true);
        assertThat(baozun.get("available")).isEqualTo(true);
        assertThat(baison.get("inventoryPromise")).isEqualTo(false);
        assertThat(baison.get("allocationImplemented")).isEqualTo(false);
        assertThat(baison.get("mappedFrom")).isEqualTo("BAISON_V1");
        assertThat(baozun.get("mappedFrom")).isEqualTo("BAOZUN_V1");
        assertThat(baison.get("source")).isEqualTo("OMS_SIMULATOR:oms-baison");
        assertThat(baison.get("simulated")).isEqualTo(true);
        assertThat(baison.get("observedAt")).isNotNull();
        assertThat(baison.get("expiresAt")).isNotNull();
        assertThat(baison.get("version")).isEqualTo("2.1.0");
        assertThat(baison.get("retryable")).isEqualTo(false);
        assertThat(baison.get("explicitReject")).isEqualTo(false);
        assertThat(baison.get("cacheable")).isEqualTo(true);
        assertThat(baison.get("tenantId")).isEqualTo("maison-a");
        assertThat(baison.get("maisonId")).isEqualTo("maison-a");
        assertThat(baison.get("marketId")).isEqualTo("cn");
        assertThat(baison.get("sellingEntityId")).isEqualTo("SE-1");
        assertThat(baison.get("nodeCode")).isEqualTo("N1");
        assertThat(baison.get("channel")).isEqualTo("web");
        assertThat(baison.get("projectionId")).isNotNull();

        assertThat(cachedBaison.get("retryable")).isEqualTo(false);
        assertThat(cachedBaison.get("explicitReject")).isEqualTo(false);
        assertThat(cachedBaison.get("cacheable")).isEqualTo(true);
        assertThat(cachedBaison.get("mappedFrom")).isEqualTo("BAISON_V1");
        assertThat(cachedBaison.get("inventoryPromise")).isEqualTo(false);
        assertThat(cachedBaison.get("allocationImplemented")).isEqualTo(false);
    }

    @Test
    void simulatedFalseWithSimEndpointIsStillMarkedSimulator() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Connector connector = connector("oms-baison", "OMS-Baison", "2.1.0");
        connector.setSimulated(false);
        ConnectorInstance instance = instance("oms-baison-nonprod");
        instance.setSimulated(false);

        Map<String, Object> result = service.query(scope, connector, instance,
            Map.of("sku", "RING-SIM", "quantity", 1));

        assertThat(result.get("simulated")).isEqualTo(true);
        assertThat(result.get("source")).isEqualTo("OMS_SIMULATOR:oms-baison");
        assertThat(result.get("status")).isEqualTo("AVAILABLE");
    }

    @Test
    void liveHttpCallIsMarkedHttpAndNotSimulated() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/inventory/stock", exchange -> {
            byte[] body = ("{\"code\":\"0\",\"data\":{\"skuCode\":\"RING-HTTP\",\"stockQty\":3,"
                + "\"warehouseCode\":\"N1\",\"stockVersion\":\"v9\"}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ReflectionTestUtils.setField(service, "simulatorAllowed", false);
            TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
                .marketId("cn").sellingEntityId("SE-1").build();
            Connector connector = connector("oms-baison", "OMS-Baison", "2.1.0");
            connector.setSimulated(false);
            ConnectorInstance instance = instance("oms-baison-prod");
            instance.setSimulated(false);
            instance.setEnvironment("prod");
            instance.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());

            Map<String, Object> result = service.query(scope, connector, instance,
                Map.of("sku", "RING-HTTP", "quantity", 3, "nodeCode", "N1"));

            assertThat(result.get("status")).isEqualTo("AVAILABLE");
            assertThat(result.get("available")).isEqualTo(true);
            assertThat(result.get("simulated")).isEqualTo(false);
            assertThat(result.get("source")).isEqualTo("OMS_HTTP:oms-baison");
            assertThat(result.get("mappedFrom")).isEqualTo("BAISON_V1");
            assertThat(result.get("version")).isEqualTo("v9");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void isolatesProjectionBySellingEntityNodeAndChannelAndDoesNotCacheRejects() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Map<String, Object> request = Map.of("sku", "RING-001", "quantity", 2, "channel", "web", "nodeCode", "N1");
        service.query(scope, connector("oms-baison", "OMS-Baison", "2.1.0"), instance("oms-baison-nonprod"), request);
        TransactionScope otherScope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-2").build();
        service.query(otherScope, connector("oms-baison", "OMS-Baison", "2.1.0"), instance("oms-baison-nonprod"),
            Map.of("sku", "RING-001", "quantity", 1, "channel", "web", "nodeCode", "N1"));

        assertThat(store).hasSize(2);
        assertThat(service.cached(scope, "RING-001", "web", "N1", null).get("sellingEntityId")).isEqualTo("SE-1");
        assertThat(service.cached(otherScope, "RING-001", "web", "N1", null).get("quantity")).isEqualTo(1);
        assertThatThrownBy(() -> service.cached(otherScope, "RING-001", "web", "N1", "SE-1"))
            .isInstanceOf(DcException.class);

        Map<String, Object> rejected = service.query(scope,
            connector("oms-baozun", "OMS-Baozun", "1.8.3"), instance("oms-baozun-nonprod"),
            Map.of("sku", "RING-001", "quantity", 2, "channel", "web", "nodeCode", "N1", "simulateResult", "rejected"));
        assertThat(rejected.get("status")).isEqualTo("OUT_OF_STOCK");
        assertThat(rejected.get("available")).isEqualTo(false);
        assertThat(rejected.get("explicitReject")).isEqualTo(true);
        assertThat(rejected.get("cacheable")).isEqualTo(false);
        assertThat(rejected.get("projectionId")).isNull();
        // Latest non-available result invalidates the stale AVAILABLE projection.
        assertThatThrownBy(() -> service.cached(scope, "RING-001", "web", "N1", null))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("No sellable projection");
        assertThat(store).hasSize(1);
    }

    @Test
    void failureStatusesAreExplicitUnknownOrRejectAndNeverCachedAsAvailable() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Connector connector = connector("oms-baozun", "OMS-Baozun", "1.8.3");
        ConnectorInstance instance = instance("oms-baozun-nonprod");

        Map<String, String> expectations = Map.of(
            "timeout", "TIMEOUT",
            "unavailable", "UNAVAILABLE",
            "auth_error", "AUTH_ERROR",
            "config_error", "CONFIG_ERROR",
            "unknown", "UNKNOWN",
            "out_of_stock", "OUT_OF_STOCK",
            "missing_field", "CONFIG_ERROR");
        int i = 0;
        for (Map.Entry<String, String> entry : expectations.entrySet()) {
            String sku = "RING-FAIL-" + (i++);
            Map<String, Object> result = service.query(scope, connector, instance,
                Map.of("sku", sku, "quantity", 2, "simulateResult", entry.getKey()));
            assertThat(result.get("status")).isEqualTo(entry.getValue());
            assertThat(result.get("available")).isEqualTo(false);
            assertThat(result.get("quantity")).isEqualTo(0);
            assertThat(result.get("cacheable")).isEqualTo(false);
            assertThat(result.get("simulated")).isEqualTo(true);
            assertThat(result.get("source")).isEqualTo("OMS_SIMULATOR:oms-baozun");
            assertThat(String.valueOf(result.get("mappedFrom"))).isNotBlank();
            assertThat(result.get("inventoryPromise")).isEqualTo(false);
            assertThat(result.get("allocationImplemented")).isEqualTo(false);
            assertThat(result.get("explicitReject")).isEqualTo("OUT_OF_STOCK".equals(entry.getValue()));
            if (entry.getKey().equals("timeout") || entry.getKey().equals("unavailable")
                    || entry.getKey().equals("unknown")) {
                assertThat(result.get("retryable")).isEqualTo(true);
            } else {
                assertThat(result.get("retryable")).isEqualTo(false);
            }
            String finalSku = sku;
            assertThatThrownBy(() -> service.cached(scope, finalSku, "web", "DEFAULT", null))
                .isInstanceOf(DcException.class);
        }
        assertThat(store).isEmpty();
    }

    @Test
    void missingFieldsTimeoutAndDisabledSimulatorNeverYieldFakeSuccess() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Map<String, Object> missing = service.query(scope,
            connector("oms-baison", "OMS-Baison", "2.1.0"), instance("oms-baison-nonprod"),
            Map.of("sku", "RING-001", "simulateResult", "missing_field"));
        assertThat(missing.get("status")).isEqualTo("CONFIG_ERROR");
        assertThat(missing.get("available")).isEqualTo(false);

        Map<String, Object> timeout = service.query(scope,
            connector("oms-baozun", "OMS-Baozun", "1.8.3"), instance("oms-baozun-nonprod"),
            Map.of("sku", "RING-001", "simulateResult", "timeout"));
        assertThat(timeout.get("status")).isEqualTo("TIMEOUT");
        assertThat(timeout.get("available")).isEqualTo(false);
        assertThat(timeout.get("retryable")).isEqualTo(true);
        assertThat(timeout.get("simulated")).isEqualTo(true);

        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        assertThatThrownBy(() -> service.query(scope,
            connector("oms-baison", "OMS-Baison", "2.1.0"), instance("oms-baison-nonprod"),
            Map.of("sku", "RING-001", "simulateResult", "available")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Simulator is disabled");
    }

    @Test
    void configuredProviderProfileDrivesMappingAndAuthWithoutConnectorIdConvention() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StringBuilder authHeader = new StringBuilder();
        StringBuilder rawQuery = new StringBuilder();
        server.createContext("/api/inventory/query", exchange -> {
            authHeader.append(exchange.getRequestHeaders().getFirst("Authorization"));
            rawQuery.append(exchange.getRequestURI().getRawQuery());
            byte[] body = ("{\"success\":true,\"result\":{\"itemCode\":\"RING/001\","
                + "\"availableQuantity\":7,\"nodeCode\":\"N1\",\"dataVersion\":\"v42\"}}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        try {
            ReflectionTestUtils.setField(service, "simulatorAllowed", false);
            MockEnvironment env = new MockEnvironment().withProperty("OMS_TEST_TOKEN", "s3cret-token");
            ReflectionTestUtils.setField(service, "credentialResolver", new ConnectorCredentialResolver(env));
            TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
                .marketId("cn").sellingEntityId("SE-1").build();
            Connector connector = connector("oms-custom", "Custom OMS", "3.0.0");
            connector.setSimulated(false);
            ConnectorInstance instance = instance("oms-custom-prod");
            instance.setSimulated(false);
            instance.setEnvironment("prod");
            instance.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
            instance.setProvider("CUSTOM");
            instance.setMappingProfile("BAOZUN_V1");
            instance.setAuthMode("BEARER");
            instance.setCredentialRef("env:OMS_TEST_TOKEN");

            Map<String, Object> result = service.query(scope, connector, instance,
                Map.of("sku", "RING/001", "quantity", 7, "nodeCode", "N1"));

            assertThat(result.get("status")).isEqualTo("AVAILABLE");
            assertThat(result.get("mappedFrom")).isEqualTo("BAOZUN_V1");
            assertThat(result.get("quantity")).isEqualTo(7);
            assertThat(result.get("simulated")).isEqualTo(false);
            assertThat(result.get("operationStatus")).isEqualTo("COMPLETED");
            assertThat(result.get("operationSucceeded")).isEqualTo(true);
            assertThat(authHeader.toString()).isEqualTo("Bearer s3cret-token");
            assertThat(rawQuery.toString()).contains("itemCode=RING%2F001").contains("nodeCode=N1");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsEmptyBodyAndUnknownSimulationModesAndMarksOutOfStockCompleted() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build();
        Connector connector = connector("oms-baison", "OMS-Baison", "2.1.0");
        ConnectorInstance instance = instance("oms-baison-nonprod");
        assertThatThrownBy(() -> service.query(scope, connector, instance, null))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("request body is required");
        assertThatThrownBy(() -> service.query(scope, connector, instance,
            Map.of("sku", "RING-001", "simulateResult", "bogus")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Unsupported simulateResult");
        Map<String, Object> out = service.query(scope, connector, instance,
            Map.of("sku", "RING-001", "simulateResult", "out_of_stock"));
        assertThat(out.get("status")).isEqualTo("OUT_OF_STOCK");
        assertThat(out.get("operationStatus")).isEqualTo("COMPLETED");
        assertThat(out.get("operationSucceeded")).isEqualTo(true);
    }

    @Test
    void groupWorkspaceCannotQueryOrReadSellableInventory() {
        TransactionScope scope = TransactionScope.builder().tenantId("group").build();
        assertThatThrownBy(() -> service.query(scope,
            connector("oms-baison", "OMS-Baison", "2.1.0"), instance("oms-baison-nonprod"),
            Map.of("sku", "RING-001")))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Group workspace");
        assertThatThrownBy(() -> service.cached(scope, "RING-001", "web", "N1", null))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Group workspace");
    }
}
