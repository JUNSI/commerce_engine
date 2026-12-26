package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Real HTTP transport for external spokes (OMS/CRM/OCP/Carrier/Fapiao/Marketplace2).
 *
 * <p>Only used in live mode with transport-wired=true; any missing configuration remains
 * fail-closed through {@link SpokeGate}. Provides bounded retries for reads/idempotent
 * calls, per-spoke circuit breaker, resolved credentials from non-secret references,
 * trace propagation, audit logging and real telemetry. Secrets are never logged.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpokeHttpTransport {

    private static final int FAILURE_THRESHOLD = 5;
    private static final long CIRCUIT_OPEN_MS = 30_000L;

    private final SpokeReadinessService readinessService;
    private final SpokeGate spokeGate;
    private final SpokeTelemetry telemetry;
    private final Environment environment;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    private final Map<String, CircuitState> circuits = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private com.deepcommerce.common.web.audit.SiemAuditForwarder auditForwarder;

    @Value("${ce.spokes.transport.timeout-ms:2500}")
    private long defaultTimeoutMs;

    @Value("${ce.spokes.transport.max-retries:1}")
    private int maxRetries;

    @Value("${ce.spokes.transport.circuit-failure-threshold:5}")
    private int failureThreshold;

    @Value("${ce.spokes.transport.circuit-open-seconds:30}")
    private long circuitOpenSeconds;

    public record TransportResult(int status, Map<String, Object> body, long latencyMs, int attempts) {}

    public Map<String, Object> call(String key, String method, String path, Object body,
                                    Map<String, String> headers, String idempotencyKey) {
        String normalizedKey = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        SpokeReadinessService.SpokeSettings settings = readinessService.settings(normalizedKey);
        if (!"live".equals(settings.mode())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Spoke '" + normalizedKey + "' is in " + settings.mode()
                    + " mode, not live; refusing real HTTP transport call");
        }
        spokeGate.requireLive(normalizedKey);
        CircuitState circuit = circuits.computeIfAbsent(normalizedKey, k -> new CircuitState());
        if (circuit.isOpen()) {
            telemetry.markCircuitOpen(normalizedKey, true);
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke '" + normalizedKey + "' transport circuit is OPEN; fail-closed");
        }

        String credential = resolveCredential(settings.credentialRef());
        if (credential == null || credential.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke '" + normalizedKey + "' credential reference could not be resolved: "
                    + settings.credentialRef() + " (fail-closed)");
        }
        String url = joinUrl(settings.endpoint(), path);
        String httpMethod = method == null ? "GET" : method.trim().toUpperCase(Locale.ROOT);
        boolean idempotent = "GET".equals(httpMethod) || (idempotencyKey != null && !idempotencyKey.isBlank());
        int attempts = Math.max(0, maxRetries) + 1;
        if (!idempotent) attempts = 1;
        String payload = writeBody(body);
        Map<String, String> effectiveHeaders = new LinkedHashMap<>();
        effectiveHeaders.put("Accept", "application/json");
        effectiveHeaders.put("Authorization", "Bearer " + credential);
        effectiveHeaders.put("X-CE-Spoke", normalizedKey);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            effectiveHeaders.put("Idempotency-Key", idempotencyKey.trim());
        }
        if (headers != null) effectiveHeaders.putAll(headers);
        String traceparent = TraceContext.traceparent();
        if (traceparent != null) effectiveHeaders.putIfAbsent("traceparent", traceparent);
        String traceId = TraceContext.traceIdHeader();
        if (traceId != null) effectiveHeaders.putIfAbsent(TraceContext.TRACE_ID_HEADER, traceId);

        long started = System.nanoTime();
        Exception lastError = null;
        Integer lastStatus = null;
        int performed = 0;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            performed = attempt;
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(defaultTimeoutMs, 100)));
                effectiveHeaders.forEach(builder::header);
                if (payload != null) {
                    builder.header("Content-Type", "application/json");
                    builder.method(httpMethod, HttpRequest.BodyPublishers.ofString(payload));
                } else {
                    builder.method(httpMethod, HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                long latency = elapsedMs(started);
                lastStatus = response.statusCode();
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    circuit.recordSuccess();
                    Map<String, Object> mapped = parseResponse(response.body());
                    telemetry.record(normalizedKey, httpMethod, path, response.statusCode(), latency,
                        true, performed - 1, false, null);
                    audit(normalizedKey, httpMethod, path, response.statusCode(), true, null);
                    return mapped;
                }
                if (response.statusCode() >= 500) {
                    circuit.recordFailure(failureThreshold, circuitOpenSeconds);
                    lastError = new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                        "Spoke '" + normalizedKey + "' returned HTTP " + response.statusCode());
                    if (attempt < attempts) continue;
                } else {
                    circuit.recordFailure(failureThreshold, circuitOpenSeconds);
                }
                String detail = "Spoke '" + normalizedKey + "' returned HTTP " + response.statusCode();
                telemetry.record(normalizedKey, httpMethod, path, response.statusCode(), latency,
                    false, performed - 1, circuit.isOpen(), truncate(detail, 300));
                audit(normalizedKey, httpMethod, path, response.statusCode(), false, detail);
                throw new DcException(response.statusCode() == 401 || response.statusCode() == 403
                    ? DcErrorCode.DEPENDENCY_UNAVAILABLE : DcErrorCode.DEPENDENCY_UNAVAILABLE, detail);
            } catch (DcException e) {
                throw e;
            } catch (HttpTimeoutException e) {
                lastError = e;
                circuit.recordFailure(failureThreshold, circuitOpenSeconds);
                if (attempt < attempts) continue;
            } catch (Exception e) {
                lastError = e;
                circuit.recordFailure(failureThreshold, circuitOpenSeconds);
                if (attempt < attempts) continue;
            }
        }
        long latency = elapsedMs(started);
        boolean timeout = lastError instanceof HttpTimeoutException;
        String message = "Spoke '" + normalizedKey + "' transport " + (timeout ? "timed out" : "failed")
            + " after " + performed + " attempt(s): " + (lastError == null ? "unknown" : lastError.getClass().getSimpleName());
        telemetry.record(normalizedKey, httpMethod, path, lastStatus, latency, false,
            Math.max(0, performed - 1), circuit.isOpen(), truncate(message, 300));
        audit(normalizedKey, httpMethod, path, lastStatus, false, message);
        throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, message);
    }

    private String resolveCredential(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String trimmed = ref.trim();
        String name;
        if (trimmed.startsWith("env:")) {
            name = trimmed.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) value = environment.getProperty(name);
            return value;
        }
        if (trimmed.startsWith("config:") || trimmed.startsWith("secret:")) {
            name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
            if (name.isEmpty()) return null;
            return environment.getProperty(name);
        }
        return null;
    }

    private String writeBody(Object body) {
        if (body == null) return null;
        if (body instanceof String s) return s;
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Spoke request body could not be serialized");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseResponse(String raw) {
        if (raw == null || raw.isBlank()) return new LinkedHashMap<>();
        try {
            Object parsed = objectMapper.readValue(raw, Object.class);
            if (parsed instanceof Map<?, ?> map) {
                Map<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    out.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                return out;
            }
            if (parsed instanceof List<?> list) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("items", list);
                return out;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("value", parsed);
            return out;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke returned non-JSON or malformed response");
        }
    }

    private void audit(String key, String method, String path, Integer status, boolean success, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit("deployment", "integration-runtime", "SPOKE_" + method,
                "SPOKE:" + key, path, success ? "SUCCESS" : "FAILURE",
                "status=" + status + (detail == null ? "" : ";detail=" + detail),
                TraceContext.getTraceId().orElse(null));
        } catch (Exception ignored) {
            // audit failures are logged by forwarder; never hide transport outcome
        }
    }

    private static String joinUrl(String base, String path) {
        String b = base == null ? "" : base.replaceAll("/+$", "");
        String p = path == null ? "" : path.trim();
        if (!p.isEmpty() && !p.startsWith("/")) p = "/" + p;
        return b + p;
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static final class CircuitState {
        private int failures;
        private long openUntil;

        boolean isOpen() {
            return openUntil > System.currentTimeMillis();
        }

        void recordSuccess() {
            failures = 0;
            openUntil = 0L;
        }

        void recordFailure(int threshold, long openSeconds) {
            failures++;
            if (failures >= Math.max(threshold, 1)) {
                openUntil = System.currentTimeMillis() + Math.max(openSeconds, 1) * 1000L;
                failures = 0;
            }
        }
    }
}
