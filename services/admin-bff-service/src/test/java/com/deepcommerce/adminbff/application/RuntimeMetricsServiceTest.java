package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeMetricsServiceTest {

    private RuntimeMetricsService service;

    @AfterEach
    void cleanup() {
        if (service != null) {
            service.shutdown();
        }
    }

    private static ClientResponse json(HttpStatus status, String body) {
        return ClientResponse.create(status)
            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .body(body)
            .build();
    }

    private static ClientResponse ok(String body) {
        return json(HttpStatus.OK, body);
    }

    private RuntimeMetricsService newService(org.springframework.web.reactive.function.client.ExchangeFunction fn, PendingEventRepository repo) {
        WebClient.Builder builder = WebClient.builder().exchangeFunction(fn);
        RuntimeMetricsService created = new RuntimeMetricsService(builder, repo);
        ReflectionTestUtils.setField(created, "selfServiceUrl", "http://bff:8104");
        ReflectionTestUtils.setField(created, "commerceRuntimeUrl", "http://commerce:8080");
        ReflectionTestUtils.setField(created, "paymentRuntimeUrl", "http://payment:8080");
        ReflectionTestUtils.setField(created, "integrationRuntimeUrl", "http://integration:8080");
        ReflectionTestUtils.setField(created, "managementRuntimeUrl", "http://management:8080");
        ReflectionTestUtils.setField(created, "timeoutMs", 500L);
        ReflectionTestUtils.setField(created, "cacheTtlMs", 30000L);
        return created;
    }

    private static final String NAMES = "{\"names\":["
        + "\"process.cpu.usage\",\"system.cpu.usage\",\"jvm.memory.used\",\"jvm.memory.max\","
        + "\"jvm.threads.live\",\"process.uptime\",\"disk.free\",\"disk.total\","
        + "\"http.server.requests\",\"http.server.requests.active\","
        + "\"hikaricp.connections.active\",\"hikaricp.connections.idle\",\"hikaricp.connections.pending\","
        + "\"hikaricp.connections.max\",\"hikaricp.connections.timeout\","
        + "\"ce.inbox.pending.events\",\"ce.inbox.oldest.pending.age.seconds\","
        + "\"ce.outbox.pending.events\",\"ce.outbox.oldest.pending.age.seconds\",\"ce.dlq.unresolved.events\","
        + "\"logback.events\"]}";

    private static String measure(String statistic, double value) {
        return "{\"measurements\":[{\"statistic\":\"" + statistic + "\",\"value\":" + value + "}]}";
    }

    private static String multiMeasure(double count, double totalTime, double max) {
        return "{\"measurements\":[{\"statistic\":\"COUNT\",\"value\":" + count + "},"
            + "{\"statistic\":\"TOTAL_TIME\",\"value\":" + totalTime + "},"
            + "{\"statistic\":\"MAX\",\"value\":" + max + "}]}";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> target(Map<String, Object> payload, String service) {
        List<Map<String, Object>> targets = (List<Map<String, Object>>) payload.get("targets");
        return targets.stream().filter(t -> service.equals(t.get("service"))).findFirst().orElseThrow();
    }

    @Test
    void snapshotParsesActuatorMetricsAndDerivesRates() {
        PendingEventRepository repo = mock(PendingEventRepository.class);
        AtomicInteger metricCalls = new AtomicInteger();
        service = newService(request -> {
            String url = request.url().toString();
            metricCalls.incrementAndGet();
            if (url.equals("http://commerce:8080/actuator/metrics")) return Mono.just(ok(NAMES));
            if (url.contains("/actuator/metrics/")) {
                if (url.contains("http.server.requests?")) {
                    if (url.contains("SERVER_ERROR")) return Mono.just(json(HttpStatus.NOT_FOUND, "{}"));
                    if (url.contains("CLIENT_ERROR")) return Mono.just(ok(measure("COUNT", 20)));
                    if (url.contains("SUCCESS")) return Mono.just(ok(measure("COUNT", 180)));
                }
                if (url.contains("http.server.requests") && !url.contains("active")) {
                    return Mono.just(ok(multiMeasure(200, 2.0, 0.5)));
                }
                if (url.contains("process.cpu.usage")) return Mono.just(ok(measure("VALUE", 0.25)));
                if (url.contains("system.cpu.usage")) return Mono.just(ok(measure("VALUE", 0.4)));
                if (url.contains("jvm.memory.used")) return Mono.just(ok(measure("VALUE", 512)));
                if (url.contains("jvm.memory.max")) return Mono.just(ok(measure("VALUE", 1024)));
                if (url.contains("jvm.threads.live")) return Mono.just(ok(measure("VALUE", 42)));
                if (url.contains("process.uptime")) return Mono.just(ok(measure("VALUE", 3600)));
                if (url.contains("disk.free")) return Mono.just(ok(measure("VALUE", 600)));
                if (url.contains("disk.total")) return Mono.just(ok(measure("VALUE", 1000)));
                if (url.contains("http.server.requests.active")) return Mono.just(ok(measure("VALUE", 3)));
                if (url.contains("hikaricp.connections.active")) return Mono.just(ok(measure("VALUE", 2)));
                if (url.contains("hikaricp.connections.idle")) return Mono.just(ok(measure("VALUE", 8)));
                if (url.contains("hikaricp.connections.pending")) return Mono.just(ok(measure("VALUE", 0)));
                if (url.contains("hikaricp.connections.max")) return Mono.just(ok(measure("VALUE", 10)));
                if (url.contains("hikaricp.connections.timeout")) return Mono.just(ok(measure("COUNT", 0)));
                if (url.contains("ce.inbox.pending.events")) return Mono.just(ok(measure("VALUE", 5)));
                if (url.contains("ce.inbox.oldest.pending.age.seconds")) return Mono.just(ok(measure("VALUE", 12)));
                if (url.contains("ce.outbox.pending.events")) return Mono.just(ok(measure("VALUE", 2)));
                if (url.contains("ce.outbox.oldest.pending.age.seconds")) return Mono.just(ok(measure("VALUE", 8)));
                if (url.contains("ce.dlq.unresolved.events")) return Mono.just(ok(measure("VALUE", 1)));
                if (url.contains("logback.events?") && (url.contains("level:error") || url.contains("level%3Aerror"))) return Mono.just(ok(measure("COUNT", 4)));
                if (url.contains("logback.events?") && (url.contains("level:warn") || url.contains("level%3Awarn"))) return Mono.just(ok(measure("COUNT", 9)));
            }
            return Mono.just(json(HttpStatus.NOT_FOUND, "{}"));
        }, repo);

        Map<String, Object> payload = service.snapshot();
        assertNotNull(payload.get("generatedAt"));
        Map<String, Object> commerce = target(payload, "commerce-runtime");
        assertEquals(true, commerce.get("available"));

        Map<String, Object> resources = (Map<String, Object>) commerce.get("resources");
        assertEquals(0.25, resources.get("cpuUsage"));
        assertEquals(0.5, resources.get("heapUsageRatio"));
        assertEquals(42.0, resources.get("threadsLive"));

        Map<String, Object> traffic = (Map<String, Object>) commerce.get("traffic");
        assertEquals(200.0, traffic.get("totalRequests"));
        assertEquals(180.0, traffic.get("successCount"));
        assertEquals(20.0, traffic.get("clientErrorCount"));
        // Absent SERVER_ERROR series (404 tag) is a real zero for counters, not a fabrication.
        assertEquals(0.0, traffic.get("serverErrorCount"));
        assertEquals(0.0, traffic.get("serverErrorRate"));
        assertEquals(10.0, traffic.get("avgLatencyMs"));
        assertEquals(500.0, traffic.get("maxLatencyMs"));
        assertEquals(3.0, traffic.get("activeRequests"));

        Map<String, Object> database = (Map<String, Object>) commerce.get("database");
        assertEquals(2.0, database.get("active"));
        assertEquals(10.0, database.get("max"));

        Map<String, Object> messaging = (Map<String, Object>) commerce.get("messaging");
        assertEquals(5.0, messaging.get("inboxPending"));
        assertEquals(1.0, messaging.get("dlqUnresolved"));

        Map<String, Object> logs = (Map<String, Object>) commerce.get("logs");
        assertEquals(4.0, logs.get("errorCount"));
        assertEquals(9.0, logs.get("warnCount"));

        // Targets whose actuator is absent report available=false with a reason, never zeros.
        Map<String, Object> payment = target(payload, "payment-runtime");
        assertEquals(false, payment.get("available"));
        assertEquals("ACTUATOR_HTTP_404", payment.get("error"));
        assertNull(payment.get("resources"));

        int callsAfterFirst = metricCalls.get();
        service.snapshot();
        assertEquals(callsAfterFirst, metricCalls.get(), "snapshot is cached within TTL");
    }

    @Test
    void connectionFailureIsClassifiedWithoutFabricatingMetrics() {
        PendingEventRepository repo = mock(PendingEventRepository.class);
        service = newService(request -> Mono.error(new ConnectException("refused")), repo);

        Map<String, Object> payload = service.snapshot();
        Map<String, Object> commerce = target(payload, "commerce-runtime");
        assertEquals(false, commerce.get("available"));
        assertEquals("CONNECTION_REFUSED", commerce.get("error"));
        assertNull(commerce.get("traffic"));
    }

    @Test
    void domainSummaryFailsSoftPerSection() {
        PendingEventRepository repo = mock(PendingEventRepository.class);
        when(repo.countByStatus("PENDING")).thenReturn(3L);
        when(repo.countByStatus("RETRYING")).thenReturn(1L);
        when(repo.countByStatus("FAILED")).thenReturn(2L);
        when(repo.countByStatus("CANCELLED")).thenReturn(0L);
        service = newService(request -> {
            String uri = request.url().toString();
            if (uri.endsWith("/api/v1/orders/summary")) {
                return Mono.just(ok("{\"data\":{\"totalOrders\":12,\"pendingPaymentOrders\":2,\"highRiskOrders\":1}}"));
            }
            if (uri.endsWith("/api/v1/payment-intents/summary")) {
                return Mono.just(json(HttpStatus.FORBIDDEN, "{}"));
            }
            if (uri.endsWith("/api/v1/reconciliation/summary")) {
                return Mono.just(ok("{\"data\":{\"total\":9,\"counts\":{\"MATCHED\":8,\"DISCREPANCY\":1}}}"));
            }
            if (uri.endsWith("/api/v1/returns/summary")) {
                return Mono.just(ok("{\"data\":{\"pending\":1,\"refundFailed\":2}}"));
            }
            return Mono.just(json(HttpStatus.NOT_FOUND, "{}"));
        }, repo);

        Map<String, Object> summary = service.domainSummary();

        Map<String, Object> orders = (Map<String, Object>) summary.get("orders");
        assertEquals(true, orders.get("available"));
        assertEquals(12, ((Map<String, Object>) orders.get("data")).get("totalOrders"));

        Map<String, Object> payments = (Map<String, Object>) summary.get("payments");
        assertEquals(false, payments.get("available"));
        assertEquals("HTTP_403", payments.get("error"));
        assertNull(payments.get("data"));

        Map<String, Object> reconciliation = (Map<String, Object>) summary.get("reconciliation");
        assertEquals(true, reconciliation.get("available"));

        Map<String, Object> pending = (Map<String, Object>) summary.get("pendingEvents");
        assertEquals(true, pending.get("available"));
        Map<String, Object> pendingData = (Map<String, Object>) pending.get("data");
        assertEquals(3L, pendingData.get("pending"));
        assertEquals(2L, pendingData.get("failed"));
    }
}
