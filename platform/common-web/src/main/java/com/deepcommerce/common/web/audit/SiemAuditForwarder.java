package com.deepcommerce.common.web.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tenant-scoped audit event forwarder.
 *
 * <p>Every event is written as a structured JSON line to the dedicated {@code SIEM_AUDIT}
 * logger. When {@code ce.audit.siem-url} is configured the event is also delivered with a
 * short-timeout HTTP POST (optional bearer token and {@code X-CE-Audit-Signature} HMAC-SHA256
 * over the JSON body). Delivery failures are logged and never break the business request.</p>
 */
@Slf4j
@Component
public class SiemAuditForwarder {

    private static final org.slf4j.Logger AUDIT_LOGGER = LoggerFactory.getLogger("SIEM_AUDIT");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        .build();
    private static final int QUEUE_CAPACITY = 2048;
    private final AtomicLong droppedEvents = new AtomicLong();
    private final ExecutorService executor = new ThreadPoolExecutor(
        1, 2, 60L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(QUEUE_CAPACITY),
        r -> {
            Thread t = new Thread(r, "siem-audit-forwarder");
            t.setDaemon(true);
            return t;
        },
        (r, pool) -> {
            long dropped = droppedEvents.incrementAndGet();
            if (dropped == 1 || dropped % 100 == 0) {
                log.warn("SIEM audit delivery queue is full; dropped {} event(s) so far", dropped);
            }
        });

    @Value("${ce.audit.siem-url:}")
    private String siemUrl;

    @Value("${ce.audit.siem-token:}")
    private String siemToken;

    @Value("${ce.audit.siem-secret:}")
    private String siemSecret;

    @Value("${ce.audit.source:${spring.application.name:commerce-engine}}")
    private String source;

    @Value("${ce.audit.timeout-seconds:3}")
    private long timeoutSeconds;

    public void emit(String tenantId, String actor, String action, String objectType,
                     String objectId, String outcome, String detail, String traceId) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("timestamp", Instant.now().toString());
        event.put("source", source);
        event.put("tenantId", tenantId == null ? "unknown" : tenantId);
        event.put("actor", actor == null ? "unknown" : actor);
        event.put("action", action);
        event.put("objectType", objectType);
        event.put("objectId", objectId);
        event.put("outcome", outcome);
        event.put("detail", detail);
        event.put("traceId", traceId);

        String json;
        try {
            json = objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            log.warn("Failed to serialize SIEM audit event: {}", e.getMessage());
            return;
        }
        AUDIT_LOGGER.info(json);
        if (siemUrl == null || siemUrl.isBlank()) {
            return;
        }
        try {
            executor.submit(() -> deliver(json));
        } catch (RuntimeException e) {
            log.warn("Failed to enqueue SIEM audit delivery: {}", e.getMessage());
        }
    }

    private void deliver(String json) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(siemUrl))
                .timeout(Duration.ofSeconds(Math.max(timeoutSeconds, 1)))
                .header("Content-Type", "application/json")
                .header("X-CE-Audit-Source", source)
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
            if (siemToken != null && !siemToken.isBlank()) {
                builder.header("Authorization", "Bearer " + siemToken);
            }
            if (siemSecret != null && !siemSecret.isBlank()) {
                builder.header("X-CE-Audit-Signature", hmacHex(siemSecret, json));
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("SIEM audit endpoint returned HTTP {}", response.statusCode());
            }
        } catch (Exception e) {
            log.warn("SIEM audit delivery failed: {}", e.getMessage());
        }
    }

    private static String hmacHex(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
