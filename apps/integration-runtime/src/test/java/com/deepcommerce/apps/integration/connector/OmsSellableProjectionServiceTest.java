package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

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
    void mapsDifferentBaisonAndBaozunShapesToSameStandardMeaning() {
        TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
        Map<String, Object> request = Map.of("sku", "RING-001", "quantity", 4, "channel", "web", "nodeCode", "N1");

        Map<String, Object> baison = service.query(scope, connector("oms-baison", "OMS-Baison", "2.1.0"),
            instance("oms-baison-nonprod"), request);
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
        assertThat(baison.get("observedAt")).isNotNull();
        assertThat(baison.get("expiresAt")).isNotNull();
        assertThat(baison.get("version")).isEqualTo("2.1.0");
    }

    @Test
    void isolatesProjectionBySellingEntityNodeAndChannelAndRejectsNonAvailableCacheReads() {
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
        assertThatThrownBy(() -> service.cached(scope, "RING-001", "web", "N1", null))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("not cached as success");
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
}
