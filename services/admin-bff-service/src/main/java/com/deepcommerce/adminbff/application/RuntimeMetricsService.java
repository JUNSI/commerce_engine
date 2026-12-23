package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ops monitoring aggregate for the admin console.
 *
 * <p>Scrapes each runtime's real Spring Boot Actuator metrics endpoint (the same endpoints
 * Prometheus scrapes) and normalizes them into ops key points: resource usage, HTTP traffic
 * and error counts, DB pool saturation, messaging backlog/DLQ and log error counts. Every
 * value is a real measurement; absent metrics stay {@code null} (rendered as "not collected")
 * and an unreachable target reports {@code available=false} with a reason — never fabricated
 * zeros. Host-level actuator metrics are tenant-agnostic and cached briefly; tenant-scoped
 * domain summaries are fetched live per request.</p>
 */
@Slf4j
@Service
public class RuntimeMetricsService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String STATUS_COUNT = "COUNT";
    private static final String STATUS_VALUE = "VALUE";
    private static final String STATUS_TOTAL_TIME = "TOTAL_TIME";
    private static final String STATUS_MAX = "MAX";

    private final WebClient.Builder webClientBuilder;
    private final PendingEventRepository pendingEventRepository;

    @Value("${ce.admin.health.self-url:http://localhost:${server.port:8104}}")
    private String selfServiceUrl = "http://localhost:8104";

    @Value("${service.order.url:http://commerce-runtime:8080}")
    private String commerceRuntimeUrl = "http://commerce-runtime:8080";

    @Value("${service.payment.url:http://payment-runtime:8080}")
    private String paymentRuntimeUrl = "http://payment-runtime:8080";

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationRuntimeUrl = "http://integration-runtime:8080";

    @Value("${service.management.url:http://management-runtime:8080}")
    private String managementRuntimeUrl = "http://management-runtime:8080";

    @Value("${ce.admin.monitoring.timeout-ms:1200}")
    private long timeoutMs = 1200;

    @Value("${ce.admin.monitoring.cache-ttl-ms:10000}")
    private long cacheTtlMs = 10_000;

    private final ExecutorService executor;
    private final Object cacheLock = new Object();
    private volatile CachedSnapshot cached;

    public RuntimeMetricsService(WebClient.Builder webClientBuilder, PendingEventRepository pendingEventRepository) {
        this.webClientBuilder = webClientBuilder;
        this.pendingEventRepository = pendingEventRepository;
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "runtime-metrics-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = Executors.newFixedThreadPool(8, factory);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    // ==================== Runtime actuator snapshot ====================

    public Map<String, Object> snapshot() {
        long now = System.currentTimeMillis();
        CachedSnapshot current = cached;
        if (current != null && current.expiresAtMillis > now) {
            return current.payload;
        }
        synchronized (cacheLock) {
            current = cached;
            if (current != null && current.expiresAtMillis > System.currentTimeMillis()) {
                return current.payload;
            }
            Map<String, Object> payload = collectSnapshot();
            cached = new CachedSnapshot(payload, System.currentTimeMillis() + cacheTtlMs);
            return payload;
        }
    }

    private Map<String, Object> collectSnapshot() {
        List<ServiceTarget> targets = allTargets();
        Map<String, Future<Map<String, Object>>> futures = new LinkedHashMap<>();
        for (ServiceTarget target : targets) {
            futures.put(target.name, executor.submit(() -> collectTarget(target.name, target.baseUrl)));
        }
        List<Map<String, Object>> result = new ArrayList<>();
        long overallWait = Math.max(timeoutMs * 4, 1000);
        for (Map.Entry<String, Future<Map<String, Object>>> entry : futures.entrySet()) {
            try {
                result.add(entry.getValue().get(overallWait, TimeUnit.MILLISECONDS));
            } catch (TimeoutException e) {
                entry.getValue().cancel(true);
                result.add(unavailable(entry.getKey(), "TIMEOUT"));
            } catch (ExecutionException e) {
                result.add(unavailable(entry.getKey(), classifyFailure(e.getCause())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result.add(unavailable(entry.getKey(), "INTERRUPTED"));
            }
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("generatedAt", Instant.now().toString());
        payload.put("targets", result);
        return payload;
    }

    private List<ServiceTarget> allTargets() {
        return List.of(
            new ServiceTarget("admin-bff-service", selfServiceUrl),
            new ServiceTarget("commerce-runtime", commerceRuntimeUrl),
            new ServiceTarget("payment-runtime", paymentRuntimeUrl),
            new ServiceTarget("integration-runtime", integrationRuntimeUrl),
            new ServiceTarget("management-runtime", managementRuntimeUrl)
        );
    }

    private Map<String, Object> unavailable(String service, String error) {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("service", service);
        target.put("available", false);
        target.put("error", error);
        target.put("fetchedAt", Instant.now().toString());
        target.put("resources", null);
        target.put("traffic", null);
        target.put("database", null);
        target.put("messaging", null);
        target.put("logs", null);
        return target;
    }

    private Map<String, Object> collectTarget(String service, String baseUrl) {
        WebClient client = webClientBuilder.build();
        Duration timeout = Duration.ofMillis(Math.max(timeoutMs, 100));
        Set<String> names;
        try {
            names = fetchMetricNames(client, baseUrl, timeout);
        } catch (MetricFetchException e) {
            return unavailable(service, e.reason);
        }

        boolean partial = false;
        List<String> failedMetrics = new ArrayList<>();

        // --- resources ---
        Double cpuUsage = null;
        Double systemCpuUsage = null;
        Double heapUsed = null;
        Double heapMax = null;
        Double threadsLive = null;
        Double uptimeSeconds = null;
        Double diskFree = null;
        Double diskTotal = null;
        // --- traffic ---
        Double totalRequests = null;
        Double totalTime = null;
        Double maxTime = null;
        Double successCount = null;
        Double clientErrorCount = null;
        Double serverErrorCount = null;
        Double activeRequests = null;
        // --- database ---
        Double dbActive = null;
        Double dbIdle = null;
        Double dbPending = null;
        Double dbMax = null;
        Double dbTimeout = null;
        // --- messaging ---
        Double inboxPending = null;
        Double inboxOldestAge = null;
        Double outboxPending = null;
        Double outboxOldestAge = null;
        Double dlqUnresolved = null;
        // --- logs ---
        Double logErrors = null;
        Double logWarns = null;

        try {
            if (names.contains("process.cpu.usage")) {
                Double v = first(fetchMeasurements(client, baseUrl, "process.cpu.usage", null, timeout, false), STATUS_VALUE);
                cpuUsage = v;
            }
            if (names.contains("system.cpu.usage")) {
                systemCpuUsage = first(fetchMeasurements(client, baseUrl, "system.cpu.usage", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("jvm.memory.used")) {
                heapUsed = first(fetchMeasurements(client, baseUrl, "jvm.memory.used", "area:heap", timeout, false), STATUS_VALUE);
            }
            if (names.contains("jvm.memory.max")) {
                heapMax = first(fetchMeasurements(client, baseUrl, "jvm.memory.max", "area:heap", timeout, false), STATUS_VALUE);
            }
            if (names.contains("jvm.threads.live")) {
                threadsLive = first(fetchMeasurements(client, baseUrl, "jvm.threads.live", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("process.uptime")) {
                uptimeSeconds = first(fetchMeasurements(client, baseUrl, "process.uptime", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("disk.free")) {
                diskFree = first(fetchMeasurements(client, baseUrl, "disk.free", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("disk.total")) {
                diskTotal = first(fetchMeasurements(client, baseUrl, "disk.total", null, timeout, false), STATUS_VALUE);
            }

            if (names.contains("http.server.requests")) {
                Map<String, Double> base = fetchMeasurements(client, baseUrl, "http.server.requests", null, timeout, false);
                totalRequests = first(base, STATUS_COUNT);
                totalTime = first(base, STATUS_TOTAL_TIME);
                maxTime = first(base, STATUS_MAX);
                successCount = first(fetchMeasurements(client, baseUrl, "http.server.requests", "outcome:SUCCESS", timeout, true), STATUS_COUNT);
                clientErrorCount = first(fetchMeasurements(client, baseUrl, "http.server.requests", "outcome:CLIENT_ERROR", timeout, true), STATUS_COUNT);
                serverErrorCount = first(fetchMeasurements(client, baseUrl, "http.server.requests", "outcome:SERVER_ERROR", timeout, true), STATUS_COUNT);
            }
            if (names.contains("http.server.requests.active")) {
                activeRequests = first(fetchMeasurements(client, baseUrl, "http.server.requests.active", null, timeout, false), STATUS_VALUE);
            }

            if (names.contains("hikaricp.connections.active")) {
                dbActive = first(fetchMeasurements(client, baseUrl, "hikaricp.connections.active", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("hikaricp.connections.idle")) {
                dbIdle = first(fetchMeasurements(client, baseUrl, "hikaricp.connections.idle", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("hikaricp.connections.pending")) {
                dbPending = first(fetchMeasurements(client, baseUrl, "hikaricp.connections.pending", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("hikaricp.connections.max")) {
                dbMax = first(fetchMeasurements(client, baseUrl, "hikaricp.connections.max", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("hikaricp.connections.timeout")) {
                dbTimeout = first(fetchMeasurements(client, baseUrl, "hikaricp.connections.timeout", null, timeout, true), STATUS_COUNT);
            }

            if (names.contains("ce.inbox.pending.events")) {
                inboxPending = first(fetchMeasurements(client, baseUrl, "ce.inbox.pending.events", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("ce.inbox.oldest.pending.age.seconds")) {
                inboxOldestAge = first(fetchMeasurements(client, baseUrl, "ce.inbox.oldest.pending.age.seconds", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("ce.outbox.pending.events")) {
                outboxPending = first(fetchMeasurements(client, baseUrl, "ce.outbox.pending.events", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("ce.outbox.oldest.pending.age.seconds")) {
                outboxOldestAge = first(fetchMeasurements(client, baseUrl, "ce.outbox.oldest.pending.age.seconds", null, timeout, false), STATUS_VALUE);
            }
            if (names.contains("ce.dlq.unresolved.events")) {
                dlqUnresolved = first(fetchMeasurements(client, baseUrl, "ce.dlq.unresolved.events", null, timeout, false), STATUS_VALUE);
            }

            if (names.contains("logback.events")) {
                logErrors = first(fetchMeasurements(client, baseUrl, "logback.events", "level:error", timeout, true), STATUS_COUNT);
                logWarns = first(fetchMeasurements(client, baseUrl, "logback.events", "level:warn", timeout, true), STATUS_COUNT);
            }
        } catch (MetricFetchException e) {
            // A transport-level failure mid-scrape: keep what we have, mark the snapshot partial.
            partial = true;
            failedMetrics.add(e.reason);
        }

        Map<String, Object> resources = new LinkedHashMap<>();
        resources.put("cpuUsage", cpuUsage);
        resources.put("systemCpuUsage", systemCpuUsage);
        resources.put("heapUsedBytes", heapUsed);
        resources.put("heapMaxBytes", heapMax);
        resources.put("heapUsageRatio", heapUsed != null && heapMax != null && heapMax > 0 ? heapUsed / heapMax : null);
        resources.put("threadsLive", threadsLive);
        resources.put("uptimeSeconds", uptimeSeconds);
        resources.put("diskFreeBytes", diskFree);
        resources.put("diskTotalBytes", diskTotal);

        Map<String, Object> traffic = new LinkedHashMap<>();
        traffic.put("totalRequests", totalRequests);
        traffic.put("successCount", successCount);
        traffic.put("clientErrorCount", clientErrorCount);
        traffic.put("serverErrorCount", serverErrorCount);
        traffic.put("activeRequests", activeRequests);
        traffic.put("avgLatencyMs", totalRequests != null && totalTime != null && totalRequests > 0 ? (totalTime / totalRequests) * 1000.0 : null);
        traffic.put("maxLatencyMs", maxTime != null ? maxTime * 1000.0 : null);
        traffic.put("serverErrorRate", totalRequests != null && serverErrorCount != null && totalRequests > 0 ? serverErrorCount / totalRequests : null);

        Map<String, Object> database = new LinkedHashMap<>();
        database.put("active", dbActive);
        database.put("idle", dbIdle);
        database.put("pending", dbPending);
        database.put("max", dbMax);
        database.put("timeoutCount", dbTimeout);

        Map<String, Object> messaging = new LinkedHashMap<>();
        messaging.put("inboxPending", inboxPending);
        messaging.put("inboxOldestAgeSeconds", inboxOldestAge);
        messaging.put("outboxPending", outboxPending);
        messaging.put("outboxOldestAgeSeconds", outboxOldestAge);
        messaging.put("dlqUnresolved", dlqUnresolved);

        Map<String, Object> logs = new LinkedHashMap<>();
        logs.put("errorCount", logErrors);
        logs.put("warnCount", logWarns);

        Map<String, Object> target = new LinkedHashMap<>();
        target.put("service", service);
        target.put("available", true);
        target.put("partial", partial);
        target.put("error", null);
        target.put("failedMetrics", failedMetrics.isEmpty() ? null : failedMetrics);
        target.put("fetchedAt", Instant.now().toString());
        target.put("resources", resources);
        target.put("traffic", traffic);
        target.put("database", database);
        target.put("messaging", messaging);
        target.put("logs", logs);
        return target;
    }

    private Set<String> fetchMetricNames(WebClient client, String baseUrl, Duration timeout) throws MetricFetchException {
        try {
            String body = client.get()
                .uri(baseUrl + "/actuator/metrics")
                .retrieve()
                .bodyToMono(String.class)
                .timeout(timeout)
                .block(timeout.plusMillis(100));
            Set<String> names = new LinkedHashSet<>();
            if (body != null) {
                JsonNode root = JSON.readTree(body);
                for (JsonNode n : root.path("names")) {
                    names.add(n.asText());
                }
            }
            if (names.isEmpty()) {
                throw new MetricFetchException("METRICS_EMPTY");
            }
            return names;
        } catch (WebClientResponseException e) {
            throw new MetricFetchException("ACTUATOR_HTTP_" + e.getStatusCode().value());
        } catch (Exception e) {
            throw new MetricFetchException(classifyFailure(e));
        }
    }

    /**
     * Fetches one metric series. Returns statistic→value. A missing series (HTTP 404 for a
     * tag combination) yields an empty map, unless {@code zeroOnNotFound} is set for counter
     * series that are known to be zero when absent (e.g. no 5xx yet).
     */
    private Map<String, Double> fetchMeasurements(WebClient client, String baseUrl, String metric, String tag,
                                                  Duration timeout, boolean zeroOnNotFound) throws MetricFetchException {
        UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromHttpUrl(baseUrl + "/actuator/metrics/" + metric);
        if (tag != null) {
            uriBuilder.queryParam("tag", tag);
        }
        // Pass a built URI (not a template string) so the ':' inside tag values is encoded once.
        URI uri = uriBuilder.build().encode().toUri();
        try {
            String body = client.get()
                .uri(uri)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(timeout)
                .block(timeout.plusMillis(100));
            Map<String, Double> stats = new LinkedHashMap<>();
            if (body != null) {
                JsonNode root = JSON.readTree(body);
                for (JsonNode m : root.path("measurements")) {
                    stats.put(m.path("statistic").asText(), m.path("value").asDouble());
                }
            }
            return stats;
        } catch (WebClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                if (zeroOnNotFound) {
                    Map<String, Double> zeros = new LinkedHashMap<>();
                    zeros.put(STATUS_COUNT, 0.0);
                    zeros.put(STATUS_VALUE, 0.0);
                    return zeros;
                }
                return Map.of();
            }
            throw new MetricFetchException("METRIC_HTTP_" + e.getStatusCode().value());
        } catch (Exception e) {
            throw new MetricFetchException(classifyFailure(e));
        }
    }

    private static Double first(Map<String, Double> stats, String statistic) {
        return stats == null ? null : stats.get(statistic);
    }

    // ==================== Tenant-scoped domain summary ====================

    /**
     * Live domain volume/failure summary from the owning runtimes and local pending-event
     * store. Each section fails soft: unavailable sections report {@code available=false}
     * with a reason instead of fabricated numbers.
     */
    public Map<String, Object> domainSummary() {
        Duration timeout = Duration.ofMillis(Math.max(timeoutMs * 2, 500));
        WebClient commerceClient = webClientBuilder.baseUrl(commerceRuntimeUrl).build();
        WebClient paymentClient = webClientBuilder.baseUrl(paymentRuntimeUrl).build();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("generatedAt", Instant.now().toString());
        payload.put("orders", section(() -> fetchData(commerceClient, "/api/v1/orders/summary", timeout)));
        payload.put("payments", section(() -> fetchData(paymentClient, "/api/v1/payment-intents/summary", timeout)));
        payload.put("reconciliation", section(() -> fetchData(paymentClient, "/api/v1/reconciliation/summary", timeout)));
        payload.put("returns", section(() -> fetchData(commerceClient, "/api/v1/returns/summary", timeout)));
        payload.put("pendingEvents", pendingEventsSection());
        return payload;
    }

    private Map<String, Object> pendingEventsSection() {
        Map<String, Object> section = new LinkedHashMap<>();
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("pending", pendingEventRepository.countByStatus("PENDING"));
            data.put("retrying", pendingEventRepository.countByStatus("RETRYING"));
            data.put("failed", pendingEventRepository.countByStatus("FAILED"));
            data.put("cancelled", pendingEventRepository.countByStatus("CANCELLED"));
            section.put("available", true);
            section.put("data", data);
        } catch (Exception e) {
            section.put("available", false);
            section.put("error", classifyFailure(e));
        }
        return section;
    }

    private Map<String, Object> section(DataCall call) {
        Map<String, Object> section = new LinkedHashMap<>();
        try {
            Map<String, Object> data = call.get();
            if (data == null) {
                section.put("available", false);
                section.put("error", "EMPTY_RESPONSE");
            } else {
                section.put("available", true);
                section.put("data", data);
            }
        } catch (Exception e) {
            section.put("available", false);
            section.put("error", e instanceof MetricFetchException mfe ? mfe.reason : classifyFailure(e));
        }
        return section;
    }

    @FunctionalInterface
    private interface DataCall {
        Map<String, Object> get() throws Exception;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchData(WebClient client, String path, Duration timeout) throws MetricFetchException {
        try {
            Map<String, Object> response = client.get()
                .uri(path)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(timeout)
                .block(timeout.plusMillis(100));
            if (response == null) {
                return null;
            }
            Object data = response.get("data");
            if (data instanceof Map<?, ?> map) {
                return (Map<String, Object>) map;
            }
            return null;
        } catch (WebClientResponseException e) {
            throw new MetricFetchException("HTTP_" + e.getStatusCode().value());
        } catch (Exception e) {
            throw new MetricFetchException(classifyFailure(e));
        }
    }

    private static String classifyFailure(Throwable throwable) {
        Throwable root = throwable;
        while (root != null) {
            if (root instanceof java.util.concurrent.TimeoutException
                || root.getClass().getSimpleName().contains("Timeout")) {
                return "TIMEOUT";
            }
            if (root instanceof UnknownHostException) return "DNS_NOT_RESOLVED";
            if (root instanceof ConnectException) return "CONNECTION_REFUSED";
            root = root.getCause();
        }
        return "UNAVAILABLE";
    }

    private record ServiceTarget(String name, String baseUrl) {
    }

    private record CachedSnapshot(Map<String, Object> payload, long expiresAtMillis) {
    }

    private static final class MetricFetchException extends Exception {
        final String reason;

        MetricFetchException(String reason) {
            super(reason);
            this.reason = reason;
        }
    }
}
