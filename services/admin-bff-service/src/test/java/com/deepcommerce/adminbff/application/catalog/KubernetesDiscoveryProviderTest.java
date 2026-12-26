package com.deepcommerce.adminbff.application.catalog;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class KubernetesDiscoveryProviderTest {

    private HttpServer server;
    private KubernetesDiscoveryProvider provider;
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/apis/apps/v1/namespaces/commerce-engine-prod/deployments", exchange ->
                respond(exchange, 200, """
                    {"items":[
                      {"metadata":{"name":"commerce-runtime-api","labels":{"app":"commerce-runtime-api","version":"1.0.0"}},
                       "spec":{"replicas":2,"template":{"spec":{"containers":[{"image":"deepcommerce/commerce-runtime:0.1.0"}]}}},
                       "status":{"readyReplicas":2,"availableReplicas":2,"updatedReplicas":2,
                         "conditions":[{"type":"Available","status":"True","reason":"MinimumReplicasAvailable"}]}},
                      {"metadata":{"name":"payment-runtime-api","labels":{"app":"payment-runtime-api"}},
                       "spec":{"replicas":2,"template":{"spec":{"containers":[{"image":"deepcommerce/payment-runtime:0.1.0"}]}}},
                       "status":{"readyReplicas":1,"availableReplicas":1,"updatedReplicas":2,
                         "conditions":[{"type":"Available","status":"True"}]}},
                      {"metadata":{"name":"orphan-worker","labels":{"app":"orphan-worker"}},
                       "spec":{"replicas":1,"template":{"spec":{"containers":[{"image":"deepcommerce/orphan:1.0"}]}}},
                       "status":{"readyReplicas":1,"availableReplicas":1,"updatedReplicas":1}}
                    ]}
                    """));
        server.createContext("/api/v1/namespaces/commerce-engine-prod/services", exchange ->
                respond(exchange, 200, """
                    {"items":[
                      {"metadata":{"name":"commerce-runtime-api"},
                       "spec":{"clusterIP":"10.0.0.10","ports":[{"port":8080,"name":"http"}]}},
                      {"metadata":{"name":"payment-runtime-api"},
                       "spec":{"clusterIP":"10.0.0.11","ports":[{"port":8080}]}}
                    ]}
                    """));
        server.createContext("/apis/discovery.k8s.io/v1/namespaces/commerce-engine-prod/endpointslices", exchange ->
                respond(exchange, 200, """
                    {"items":[
                      {"metadata":{"name":"commerce-runtime-api-abc","labels":{"kubernetes.io/service-name":"commerce-runtime-api"}},
                       "endpoints":[
                         {"conditions":{"ready":true,"serving":true,"terminating":false}},
                         {"conditions":{"ready":true,"serving":true,"terminating":false}}
                       ]},
                      {"metadata":{"name":"payment-runtime-api-abc","labels":{"kubernetes.io/service-name":"payment-runtime-api"}},
                       "endpoints":[
                         {"conditions":{"ready":true,"serving":true,"terminating":false}},
                         {"conditions":{"ready":false,"serving":true,"terminating":false}}
                       ]}
                    ]}
                    """));
        // Catch unmatched paths to fail loudly.
        server.createContext("/", exchange -> respond(exchange, 404, "{}"));
        server.start();

        provider = new KubernetesDiscoveryProvider();
        ReflectionTestUtils.setField(provider, "enabled", true);
        ReflectionTestUtils.setField(provider, "apiUrl", "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(provider, "configuredNamespace", "commerce-engine-prod");
        ReflectionTestUtils.setField(provider, "staticToken", "sa-token");
        ReflectionTestUtils.setField(provider, "cacheTtlMs", 60_000L);
        ReflectionTestUtils.setField(provider, "timeoutMs", 2_000L);
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        calls.incrementAndGet();
        assertEquals("Bearer sa-token", exchange.getRequestHeaders().getFirst("Authorization"));
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void discoversDeploymentsServicesAndEndpointSlicesAndCachesSnapshot() {
        ServiceDiscoverySnapshot snapshot = provider.discover();
        assertTrue(snapshot.available());
        assertEquals("kubernetes", snapshot.source());
        assertEquals("commerce-engine-prod", snapshot.namespace());
        assertEquals(3, calls.get());

        var commerce = snapshot.findWorkload("commerce-runtime-api");
        assertNotNull(commerce);
        assertEquals("commerce-runtime-api", commerce.serviceName());
        assertEquals(2, commerce.desiredReplicas());
        assertEquals(2, commerce.readyReplicas());
        assertEquals(2, commerce.endpointReady());
        assertEquals(2, commerce.endpointTotal());
        assertEquals("10.0.0.10", commerce.clusterIP());
        assertEquals(java.util.List.of(8080), commerce.servicePorts());
        assertEquals("deepcommerce/commerce-runtime:0.1.0", commerce.image());
        assertEquals("0.1.0", commerce.version());
        assertTrue(commerce.deploymentAvailable());

        var payment = snapshot.findWorkload("payment-runtime-api");
        assertNotNull(payment);
        assertEquals(2, payment.desiredReplicas());
        assertEquals(1, payment.readyReplicas());
        assertEquals(1, payment.endpointReady());
        assertEquals(2, payment.endpointTotal());

        assertNotNull(snapshot.findWorkload("orphan-worker"));

        // Second call within TTL must not hit Kubernetes API again.
        ServiceDiscoverySnapshot cached = provider.discover();
        assertEquals(3, calls.get());
        assertEquals(snapshot.workloads().size(), cached.workloads().size());
    }

    @Test
    void disabledOrFailedKubernetesDiscoveryIsExplicitlyUnavailable() {
        ReflectionTestUtils.setField(provider, "enabled", false);
        ServiceDiscoverySnapshot disabled = provider.discover();
        assertFalse(disabled.available());
        assertTrue(disabled.reason().contains("disabled"));

        ReflectionTestUtils.setField(provider, "enabled", true);
        ReflectionTestUtils.setField(provider, "apiUrl", "http://127.0.0.1:1");
        provider.invalidateCache();
        ServiceDiscoverySnapshot failed = provider.discover();
        assertFalse(failed.available());
        assertNotNull(failed.reason());
    }
}
