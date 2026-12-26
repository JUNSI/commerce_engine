package com.deepcommerce.adminbff.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DC infrastructure health probe service.
 *
 * <p>Probes DB/MQ/Redis and all registered downstream services in parallel using a bounded
 * thread pool and an overall timeout, then caches the snapshot for a short TTL so DC polling
 * cannot pile up slow sequential probes. Every probe result is structured with
 * {@code status/source/reason/checkedAt/responseTimeMs}.</p>
 */
@Slf4j
@Service
public class InfrastructureHealthService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbcTemplate;
    private final RabbitTemplate rabbitTemplate;
    private final StringRedisTemplate redisTemplate;
    private final WebClient.Builder webClientBuilder;

    @Value("${ce.admin.health.probe-timeout-ms:800}")
    private long probeTimeoutMs = 800;

    @Value("${ce.admin.health.overall-timeout-ms:2500}")
    private long overallTimeoutMs = 2500;

    @Value("${ce.admin.health.cache-ttl-ms:15000}")
    private long cacheTtlMs = 15_000;

    @Value("${ce.admin.health.self-url:http://localhost:${server.port:8104}}")
    private String selfServiceUrl = "http://localhost:8104";

    /** Legacy services are not deployed by default; keep them out of default health polling. */
    @Value("${ce.admin.health.probe-legacy-services:false}")
    private boolean probeLegacyServices = false;

    @Value("${service.order.url:http://commerce-runtime:8080}")
    private String commerceRuntimeUrl = "http://commerce-runtime:8080";

    @Value("${service.payment.url:http://payment-runtime:8080}")
    private String paymentRuntimeUrl = "http://payment-runtime:8080";

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationRuntimeUrl = "http://integration-runtime:8080";

    @Value("${service.management.url:http://management-runtime:8080}")
    private String managementRuntimeUrl = "http://management-runtime:8080";

    private final ExecutorService probeExecutor;
    private final Object cacheLock = new Object();
    private volatile CachedProbe cached;

    private static final List<ServiceEndpoint> LEGACY_SERVICES = List.of(
        // Core services
        new ServiceEndpoint("order-service", "http://ce-order-service:8081"),
        new ServiceEndpoint("payment-service", "http://ce-payment-service:8082"),
        new ServiceEndpoint("inventory-service", "http://ce-inventory-service:8083"),
        new ServiceEndpoint("cart-service", "http://ce-cart-service:8084"),
        new ServiceEndpoint("catalog-service", "http://ce-catalog-service:8085"),
        new ServiceEndpoint("customer-service", "http://ce-customer-service:8086"),
        new ServiceEndpoint("campaign-service", "http://ce-campaign-service:8087"),
        new ServiceEndpoint("store-service", "http://ce-store-service:8088"),
        new ServiceEndpoint("compliance-service", "http://ce-compliance-service:8089"),
        new ServiceEndpoint("detection-service", "http://ce-detection-service:8090"),
        new ServiceEndpoint("care-service", "http://ce-care-service:8091"),
        new ServiceEndpoint("fapiao-service", "http://ce-fapiao-service:8092"),
        new ServiceEndpoint("notification-service", "http://ce-notification-service:8093"),
        new ServiceEndpoint("delivery-service", "http://ce-delivery-service:8094"),
        new ServiceEndpoint("address-service", "http://ce-address-service:8095"),
        new ServiceEndpoint("subscription-service", "http://ce-subscription-service:8096"),
        new ServiceEndpoint("referential-service", "http://ce-referential-service:8097"),
        new ServiceEndpoint("retail-document-service", "http://ce-retail-document-service:8098"),
        new ServiceEndpoint("configuration-service", "http://ce-configuration-service:8099"),
        new ServiceEndpoint("import-export-service", "http://ce-import-export-service:8100"),
        new ServiceEndpoint("scheduler-service", "http://ce-scheduler-service:8101"),
        new ServiceEndpoint("saga-orchestrator-service", "http://ce-saga-orchestrator-service:8102"),
        new ServiceEndpoint("auth-forwarder-service", "http://ce-auth-forwarder-service:8103"),
        new ServiceEndpoint("admin-domain-service", "http://ce-admin-domain-service:8080"),
        // BFF layer
        new ServiceEndpoint("bff-crc-service", "http://ce-bff-crc:8305"),
        new ServiceEndpoint("bff-pos-service", "http://ce-bff-pos:8304"),
        new ServiceEndpoint("bff-tmall-service", "http://ce-bff-tmall:8303"),
        new ServiceEndpoint("bff-web-service", "http://ce-bff-web:8301"),
        new ServiceEndpoint("bff-wechat-service", "http://ce-bff-wechat:8302"),
        // Adapters
        new ServiceEndpoint("adapter-framework-service", "http://ce-adapter-framework:8200"),
        new ServiceEndpoint("addr-tencent-adapter-service", "http://ce-addr-tencent-adapter:8218"),
        new ServiceEndpoint("crm-webpower-adapter-service", "http://ce-crm-webpower-adapter:8220"),
        new ServiceEndpoint("fapiao-xforce-adapter-service", "http://ce-fapiao-xforce-adapter:8213"),
        new ServiceEndpoint("logi-sf-adapter-service", "http://ce-logi-sf-adapter:8211"),
        new ServiceEndpoint("logi-xforce-adapter-service", "http://ce-logi-xforce-adapter:8212"),
        new ServiceEndpoint("map-matchbox-adapter-service", "http://ce-map-matchbox-adapter:8219"),
        new ServiceEndpoint("oms-sap-adapter-service", "http://ce-oms-sap-adapter:8203"),
        new ServiceEndpoint("pay-alipay-adapter-service", "http://ce-pay-alipay-adapter:8206"),
        new ServiceEndpoint("pay-cod-adapter-service", "http://ce-pay-cod-adapter:8210"),
        new ServiceEndpoint("pay-unionpay-adapter-service", "http://ce-pay-unionpay-adapter:8208"),
        new ServiceEndpoint("pay-unionpay-ums-adapter-service", "http://ce-pay-unionpay-ums-adapter:8209"),
        new ServiceEndpoint("pay-wechat-adapter-service", "http://ce-pay-wechat-adapter:8207"),
        new ServiceEndpoint("rwf-adapter-service", "http://ce-rwf-adapter:8216"),
        new ServiceEndpoint("sap-po-adapter-service", "http://ce-sap-po-adapter:8214"),
        new ServiceEndpoint("swse-adapter-service", "http://ce-swse-adapter:8217"),
        new ServiceEndpoint("tmall-adapter-service", "http://ce-tmall-adapter:8215")
    );

    public InfrastructureHealthService(JdbcTemplate jdbcTemplate,
                                       ObjectProvider<RabbitTemplate> rabbitTemplateProvider,
                                       StringRedisTemplate redisTemplate,
                                       WebClient.Builder webClientBuilder) {
        this.jdbcTemplate = jdbcTemplate;
        this.rabbitTemplate = rabbitTemplateProvider.getIfAvailable();
        this.redisTemplate = redisTemplate;
        this.webClientBuilder = webClientBuilder;
        AtomicInteger threadCounter = new AtomicInteger();
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "dc-health-probe-" + threadCounter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.probeExecutor = Executors.newFixedThreadPool(32, threadFactory);
    }

    private List<ServiceEndpoint> allEndpoints() {
        List<ServiceEndpoint> all = new ArrayList<>();
        all.add(new ServiceEndpoint("admin-bff-service", selfServiceUrl));
        all.add(new ServiceEndpoint("commerce-runtime", commerceRuntimeUrl));
        all.add(new ServiceEndpoint("payment-runtime", paymentRuntimeUrl));
        all.add(new ServiceEndpoint("integration-runtime", integrationRuntimeUrl));
        all.add(new ServiceEndpoint("management-runtime", managementRuntimeUrl));
        if (probeLegacyServices) {
            all.addAll(LEGACY_SERVICES);
        }
        return all;
    }

    @PreDestroy
    void shutdown() {
        probeExecutor.shutdownNow();
    }

    public Map<String, Object> probeAll() {
        long now = System.currentTimeMillis();
        CachedProbe snapshot = cached;
        if (snapshot != null && snapshot.expiresAtMillis > now) {
            return deepCopy(snapshot.data);
        }
        synchronized (cacheLock) {
            now = System.currentTimeMillis();
            snapshot = cached;
            if (snapshot != null && snapshot.expiresAtMillis > now) {
                return deepCopy(snapshot.data);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            Map<String, Future<Map<String, Object>>> futures = new LinkedHashMap<>();
            futures.put("database", probeExecutor.submit(this::probeDatabase));
            futures.put("rabbitmq", probeExecutor.submit(this::probeRabbitMQ));
            futures.put("redis", probeExecutor.submit(this::probeRedis));
            for (ServiceEndpoint svc : allEndpoints()) {
                String url = "admin-bff-service".equals(svc.name) ? selfServiceUrl : svc.url;
                futures.put(svc.name, probeExecutor.submit(() -> probeService(url, svc.name)));
            }
            long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(overallTimeoutMs, 1));
            for (Map.Entry<String, Future<Map<String, Object>>> entry : futures.entrySet()) {
                String name = entry.getKey();
                String source = sourceForProbe(name);
                Future<Map<String, Object>> future = entry.getValue();
                long remaining = deadlineNanos - System.nanoTime();
                if (remaining <= 0) {
                    future.cancel(true);
                    result.put(name, failureStatus(source, "PROBE_TIMEOUT", "Overall health probe timeout exceeded", 0));
                    continue;
                }
                try {
                    result.put(name, future.get(remaining, TimeUnit.NANOSECONDS));
                } catch (TimeoutException e) {
                    future.cancel(true);
                    result.put(name, failureStatus(source, "PROBE_TIMEOUT", "Health probe timed out", overallTimeoutMs));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result.put(name, failureStatus(source, "PROBE_INTERRUPTED", "Health probe interrupted", 0));
                } catch (ExecutionException e) {
                    result.put(name, failureStatus(source, classifyFailure(e.getCause()),
                            "Health probe failed", 0));
                }
            }
            cached = new CachedProbe(deepCopy(result), System.currentTimeMillis() + Math.max(cacheTtlMs, 0));
            return result;
        }
    }

    /** Returns the cached probe snapshot without triggering probes, or null when no fresh snapshot exists. */
    public Map<String, Object> cachedSnapshot() {
        CachedProbe snapshot = cached;
        if (snapshot == null || snapshot.expiresAtMillis <= System.currentTimeMillis()) {
            return null;
        }
        return deepCopy(snapshot.data);
    }

    public Map<String, Object> probeServiceByName(String serviceName) {
        if (serviceName == null || serviceName.isBlank()) {
            return unknownServiceStatus("unknown");
        }
        String raw = serviceName.trim();
        String normalized = raw.endsWith("-service") ? raw : raw + "-service";
        CachedProbe snapshot = cached;
        if (snapshot != null && snapshot.expiresAtMillis > System.currentTimeMillis()) {
            if (snapshot.data.get(raw) instanceof Map<?, ?> cachedRaw) return deepCopyMap(cachedRaw);
            if (snapshot.data.get(normalized) instanceof Map<?, ?> cachedStatus) return deepCopyMap(cachedStatus);
        }
        for (ServiceEndpoint svc : allEndpoints()) {
            if (svc.name.equals(raw) || svc.name.equals(normalized)) {
                String url = "admin-bff-service".equals(svc.name) ? selfServiceUrl : svc.url;
                // Single-service lookups still refresh the bounded shared cache so subsequent
                // list/detail traffic cannot bypass the TTL cache and multiply probes.
                Map<String, Object> batch = probeAll();
                if (batch.get(svc.name) instanceof Map<?, ?> cachedValue) {
                    return deepCopyMap((Map<String, Object>) cachedValue);
                }
                return probeService(url, svc.name);
            }
        }
        return unknownServiceStatus(serviceName);
    }

    public List<String> listServiceNames() {
        return allEndpoints().stream().map(s -> s.name).toList();
    }

    public Map<String, Object> probeDatabase() {
        long start = System.currentTimeMillis();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return status("UP", "jdbc", "CONNECTED", "Connected", start);
        } catch (Exception e) {
            log.warn("Database health check failed: {}", e.getClass().getSimpleName());
            return status("DOWN", "jdbc", classifyFailure(e), "Database connection failed", start);
        }
    }

    public Map<String, Object> probeRabbitMQ() {
        long start = System.currentTimeMillis();
        if (rabbitTemplate == null) {
            return status("DISABLED", "amqp", "NOT_CONFIGURED",
                    "RabbitMQ not configured in this environment", start);
        }
        try {
            rabbitTemplate.execute(channel -> {
                channel.queueDeclarePassive("health.check");
                return true;
            });
            return status("UP", "amqp", "CONNECTED", "Connected", start);
        } catch (Exception e) {
            try {
                rabbitTemplate.getConnectionFactory().createConnection().close();
                return status("UP", "amqp", "CONNECTED", "Connected (queue not declared)", start);
            } catch (Exception connEx) {
                log.warn("RabbitMQ health check failed: {}", connEx.getClass().getSimpleName());
                return status("DOWN", "amqp", classifyFailure(connEx), "RabbitMQ connection failed", start);
            }
        }
    }

    public Map<String, Object> probeRedis() {
        long start = System.currentTimeMillis();
        try {
            String pong = redisTemplate.getConnectionFactory()
                    .getConnection()
                    .ping();
            if ("PONG".equalsIgnoreCase(pong)) {
                return status("UP", "redis", "PONG", "PONG", start);
            }
            return status("DOWN", "redis", "UNEXPECTED_RESPONSE", "Unexpected Redis response", start);
        } catch (Exception e) {
            log.warn("Redis health check failed: {}", e.getClass().getSimpleName());
            return status("DOWN", "redis", classifyFailure(e), "Redis connection failed", start);
        }
    }

    public Map<String, Object> probeService(String baseUrl, String serviceName) {
        long start = System.currentTimeMillis();
        WebClient client = webClientBuilder.build();
        Duration timeout = Duration.ofMillis(Math.max(probeTimeoutMs, 50));
        try {
            String response = client.get()
                    .uri(baseUrl + "/actuator/health")
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(timeout)
                    .block(timeout.plusMillis(100));
            String actuatorStatus = parseActuatorStatus(response);
            if ("UP".equalsIgnoreCase(actuatorStatus)) {
                return status("UP", "http-actuator", "ACTUATOR_UP", "Actuator reported UP", start);
            }
            String safeStatus = actuatorStatus == null || actuatorStatus.isBlank()
                    ? "UNKNOWN" : actuatorStatus.toUpperCase();
            return status("DOWN", "http-actuator", "ACTUATOR_" + safeStatus,
                    "Actuator reported " + safeStatus, start);
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return probeRootFallback(client, baseUrl, start, timeout);
            }
            int code = ex.getStatusCode().value();
            return status("DOWN", "http-actuator", "ACTUATOR_HTTP_" + code,
                    "Actuator returned HTTP " + code, start);
        } catch (Exception e) {
            String reason = classifyFailure(e);
            log.warn("{} health check failed: {}", serviceName, reason);
            return status("DOWN", "http-actuator", reason, "Health probe failed", start);
        }
    }

    private Map<String, Object> probeRootFallback(WebClient client, String baseUrl, long start, Duration timeout) {
        try {
            Integer statusCode = client.get()
                    .uri(baseUrl + "/")
                    .exchangeToMono(response -> Mono.just(response.statusCode().value()))
                    .timeout(timeout)
                    .block(timeout.plusMillis(100));
            if (statusCode != null && statusCode < 500) {
                return status("UP", "http-root", "ROOT_REACHABLE",
                        "Service reachable (no actuator)", start);
            }
            return status("DOWN", "http-root", "ROOT_PROBE_HTTP_ERROR",
                    "Root probe returned HTTP " + (statusCode == null ? "unknown" : statusCode), start);
        } catch (Exception fallbackEx) {
            log.warn("Root fallback probe failed for {}: {}", baseUrl, classifyFailure(fallbackEx));
            return status("DOWN", "http-root", "ROOT_PROBE_FAILED",
                    "Service reachability probe failed", start);
        }
    }

    private String parseActuatorStatus(String response) {
        if (response == null || response.isBlank()) {
            return null;
        }
        try {
            JsonNode node = JSON.readTree(response);
            JsonNode statusNode = node.get("status");
            return statusNode != null ? statusNode.asText() : null;
        } catch (Exception ignored) {
            String trimmed = response.trim();
            return trimmed.equalsIgnoreCase("UP") || trimmed.equalsIgnoreCase("DOWN") ? trimmed : null;
        }
    }

    private Map<String, Object> status(String status, String source, String reason, String detail, long start) {
        Map<String, Object> result = new LinkedHashMap<>();
        long latency = Math.max(0, System.currentTimeMillis() - start);
        result.put("status", status);
        result.put("source", source);
        result.put("reason", reason);
        result.put("detail", detail);
        result.put("responseTimeMs", latency);
        result.put("latencyMs", latency);
        result.put("checkedAt", Instant.now().toString());
        return result;
    }

    private String sourceForProbe(String name) {
        return switch (name) {
            case "database" -> "jdbc";
            case "rabbitmq" -> "amqp";
            case "redis" -> "redis";
            default -> "http-actuator";
        };
    }

    private Map<String, Object> failureStatus(String source, String reason, String detail, long latency) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "DOWN");
        result.put("source", source);
        result.put("reason", reason);
        result.put("detail", detail);
        result.put("responseTimeMs", latency);
        result.put("latencyMs", latency);
        result.put("checkedAt", Instant.now().toString());
        return result;
    }

    private Map<String, Object> unknownServiceStatus(String serviceName) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "UNKNOWN");
        result.put("source", "service-registry");
        result.put("reason", "NOT_IN_REGISTRY");
        result.put("detail", "Service not found in registry: " + serviceName);
        result.put("responseTimeMs", 0);
        result.put("latencyMs", 0);
        result.put("checkedAt", Instant.now().toString());
        return result;
    }

    private String classifyFailure(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth++ < 8) {
            if (current instanceof TimeoutException || current instanceof java.util.concurrent.TimeoutException) {
                return "TIMEOUT";
            }
            if (current instanceof UnknownHostException) {
                return "DNS_NOT_RESOLVED";
            }
            if (current instanceof ConnectException) {
                return "CONNECTION_REFUSED";
            }
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(java.util.Locale.ROOT);
            if (message.contains("timed out") || message.contains("timeout")) {
                return "TIMEOUT";
            }
            if (message.contains("failed to resolve") || message.contains("unknownhost")
                    || message.contains("name or service not known") || message.contains("nodename nor servname")) {
                return "DNS_NOT_RESOLVED";
            }
            if (message.contains("connection refused")) {
                return "CONNECTION_REFUSED";
            }
            current = current.getCause();
        }
        return "PROBE_FAILED";
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> deepCopy(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            copy.put(entry.getKey(), deepCopyValue(entry.getValue()));
        }
        return copy;
    }

    private Map<String, Object> deepCopyMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            copy.put(String.valueOf(entry.getKey()), deepCopyValue(entry.getValue()));
        }
        return copy;
    }

    private Object deepCopyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return deepCopyMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            for (Object item : list) copy.add(deepCopyValue(item));
            return copy;
        }
        return value;
    }

    private record ServiceEndpoint(String name, String url) {}

    private record CachedProbe(Map<String, Object> data, long expiresAtMillis) {}
}
