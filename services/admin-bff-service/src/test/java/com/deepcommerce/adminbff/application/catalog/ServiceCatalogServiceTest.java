package com.deepcommerce.adminbff.application.catalog;

import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.application.catalog.ServiceDiscoverySnapshot.DiscoveredWorkload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceCatalogServiceTest {

    private ServiceRegistryService registry;
    private InfrastructureHealthService health;
    private KubernetesDiscoveryProvider kubernetes;
    private ServiceCatalogService catalog;

    private Map<String, Object> meta(String name, String lifecycle, String k8sService, String embeddedIn) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("displayName", name.toUpperCase());
        m.put("lifecycle", lifecycle);
        if (k8sService != null) m.put("k8sService", k8sService);
        if (embeddedIn != null) m.put("embeddedIn", embeddedIn);
        return m;
    }

    @BeforeEach
    void setUp() {
        registry = mock(ServiceRegistryService.class);
        health = mock(InfrastructureHealthService.class);
        kubernetes = mock(KubernetesDiscoveryProvider.class);
        List<Map<String, Object>> metas = List.of(
                meta("commerce-runtime", "active", "commerce-runtime-api", null),
                meta("payment-runtime", "active", "payment-runtime-api", null),
                meta("admin-bff", "active", "admin-bff-service", null),
                meta("order", "embedded", null, "commerce-runtime"),
                meta("compliance", "conditional", null, null),
                meta("legacy", "legacy-retired", null, null)
        );
        when(registry.listServicesMeta()).thenReturn(metas);
        when(registry.listAllServices()).thenReturn(List.of(
                "commerce-runtime", "payment-runtime", "admin-bff", "order", "compliance", "legacy"));
        when(registry.getServiceMeta(anyString())).thenAnswer(inv -> metas.stream()
                .filter(m -> m.get("name").equals(inv.getArgument(0))).findFirst().orElse(null));

        Map<String, Object> probe = new LinkedHashMap<>();
        probe.put("commerce-runtime", Map.of("status", "UP", "source", "http-actuator", "reason", "ACTUATOR_UP"));
        probe.put("payment-runtime", Map.of("status", "DOWN", "source", "http-actuator", "reason", "ACTUATOR_HTTP_503"));
        probe.put("admin-bff-service", Map.of("status", "UP", "source", "http-actuator", "reason", "ACTUATOR_UP"));
        when(health.probeAll()).thenReturn(probe);

        catalog = new ServiceCatalogService(registry, health, new StaticServiceDiscoveryProvider(), kubernetes);
        ReflectionTestUtils.setField(catalog, "discoveryMode", "static");
    }

    @Test
    void staticModeSeparatesEmbeddedRetiredAndMonitoredServices() {
        List<Map<String, Object>> operationalEntries = catalog.listCatalog(false);
        assertFalse(operationalEntries.stream().anyMatch(e -> "legacy".equals(e.get("name"))));
        List<Map<String, Object>> entries = catalog.listCatalog();
        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
        entries.forEach(e -> byName.put(String.valueOf(e.get("name")), e));

        assertEquals("STATIC", byName.get("commerce-runtime").get("deploymentStatus"));
        assertEquals("UP", ((Map<?, ?>) byName.get("commerce-runtime").get("health")).get("status"));
        assertEquals("DOWN", ((Map<?, ?>) byName.get("payment-runtime").get("health")).get("status"));
        assertEquals("EMBEDDED", byName.get("order").get("deploymentStatus"));
        assertEquals("EMBEDDED", ((Map<?, ?>) byName.get("order").get("health")).get("status"));
        assertEquals("UP", ((Map<?, ?>) byName.get("order").get("health")).get("runtimeStatus"));
        assertEquals("NOT_MONITORED", byName.get("compliance").get("deploymentStatus"));
        assertEquals("RETIRED", byName.get("legacy").get("deploymentStatus"));

        Map<String, Object> summary = catalog.summary();
        assertEquals("static", summary.get("discoverySource"));
        assertEquals(true, summary.get("discoveryAvailable"));
        assertEquals(5, ((Number) summary.get("total")).intValue());
        assertEquals(6, ((Number) summary.get("registryTotal")).intValue());
        assertEquals(2, ((Number) summary.get("up")).intValue());
        assertEquals(1, ((Number) summary.get("down")).intValue());
        assertEquals(1, ((Number) summary.get("embedded")).intValue());
        assertEquals(1, ((Number) summary.get("retired")).intValue());
        assertEquals(1, ((Number) summary.get("notMonitored")).intValue());

        Map<String, Object> drift = catalog.drift();
        assertEquals("static", drift.get("discoverySource"));
        assertEquals(false, drift.get("driftApplicable"));
        assertEquals(false, drift.get("driftDetected"));
        verify(health, atLeastOnce()).probeAll();
    }

    @Test
    void kubernetesModeUsesWorkloadReadinessAndReportsDrift() {
        ReflectionTestUtils.setField(catalog, "discoveryMode", "kubernetes");
        when(kubernetes.isEnabled()).thenReturn(true);
        when(kubernetes.configuredNamespace()).thenReturn("commerce-engine-prod");
        Map<String, DiscoveredWorkload> workloads = new LinkedHashMap<>();
        workloads.put("commerce-runtime-api", workload("commerce-runtime-api", 2, 2, 2, true));
        workloads.put("payment-runtime-api", workload("payment-runtime-api", 2, 1, 1, true));
        workloads.put("admin-bff-service", workload("admin-bff-service", 2, 0, 0, false));
        workloads.put("orphan-service", workload("orphan-service", 1, 1, 1, true));
        when(kubernetes.discover()).thenReturn(new ServiceDiscoverySnapshot(
                "kubernetes", true, null, "commerce-engine-prod", Instant.now(), workloads));

        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
        catalog.listCatalog().forEach(e -> byName.put(String.valueOf(e.get("name")), e));

        assertEquals("DEPLOYED", byName.get("commerce-runtime").get("deploymentStatus"));
        assertEquals("UP", ((Map<?, ?>) byName.get("commerce-runtime").get("health")).get("status"));
        assertNotNull(byName.get("commerce-runtime").get("kubernetes"));
        assertEquals("DEGRADED", ((Map<?, ?>) byName.get("payment-runtime").get("health")).get("status"));
        assertEquals("DOWN", ((Map<?, ?>) byName.get("admin-bff").get("health")).get("status"));
        assertEquals("NOT_DEPLOYED", byName.get("compliance").get("deploymentStatus"));
        assertEquals("EMBEDDED", byName.get("order").get("deploymentStatus"));
        assertEquals("UP", ((Map<?, ?>) byName.get("order").get("health")).get("runtimeStatus"));
        assertEquals("RETIRED", byName.get("legacy").get("deploymentStatus"));
        assertTrue(byName.containsKey("orphan-service"));
        assertEquals(true, byName.get("orphan-service").get("registryMissing"));

        Map<String, Object> drift = catalog.drift();
        assertEquals("kubernetes", drift.get("discoverySource"));
        assertEquals(true, drift.get("driftApplicable"));
        assertTrue(((List<?>) drift.get("unregisteredWorkloads")).contains("orphan-service"));
        assertEquals(true, drift.get("driftDetected"));
        verifyNoInteractions(health);
    }

    @Test
    void kubernetesFailureFallsBackToExplicitStaticFallback() {
        ReflectionTestUtils.setField(catalog, "discoveryMode", "kubernetes");
        when(kubernetes.isEnabled()).thenReturn(true);
        when(kubernetes.configuredNamespace()).thenReturn("commerce-engine-prod");
        when(kubernetes.discover()).thenReturn(ServiceDiscoverySnapshot.unavailable(
                "kubernetes", "HTTP 403 Forbidden", "commerce-engine-prod"));

        Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
        catalog.listCatalog().forEach(e -> byName.put(String.valueOf(e.get("name")), e));
        assertEquals("static-fallback", byName.get("commerce-runtime").get("discoverySource"));
        assertEquals("STATIC_FALLBACK", byName.get("commerce-runtime").get("deploymentStatus"));
        assertEquals("UP", ((Map<?, ?>) byName.get("commerce-runtime").get("health")).get("status"));

        Map<String, Object> summary = catalog.summary();
        assertEquals("static-fallback", summary.get("discoverySource"));
        assertEquals(false, summary.get("discoveryAvailable"));
        assertEquals("HTTP 403 Forbidden", summary.get("discoveryReason"));
        Map<String, Object> drift = catalog.drift();
        assertEquals(false, drift.get("driftApplicable"));
        assertEquals(false, drift.get("driftDetected"));
    }

    private DiscoveredWorkload workload(String name, int desired, int ready, int endpointReady, boolean available) {
        return new DiscoveredWorkload(name, name, "commerce-engine-prod", desired, ready, ready, desired,
                "deepcommerce/" + name + ":0.1.0", "0.1.0", "10.0.0.1", List.of(8080),
                endpointReady, endpointReady, Math.max(desired, endpointReady), available,
                available ? List.of("Available=True") : List.of("Available=False"),
                Map.of("app", name));
    }
}
