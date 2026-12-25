package com.deepcommerce.payment.application.channel;

import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Real HTTP PSP transport used only when {@code ce.spokes.psp.mode=live} and
 * {@code ce.spokes.psp.transport-wired=true}. Calls the configured PSP endpoint with a
 * non-secret credential reference resolved at runtime. Timeouts return an UNKNOWN outcome
 * (never SUCCESS) so callers keep the original reference queryable; non-2xx/malformed
 * responses fail closed. Secrets are never logged or returned in responses.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PspHttpTransport {

    private final ObjectMapper objectMapper;
    private final Environment environment;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    @Value("${ce.spokes.psp.mode:simulated}")
    private String mode;

    @Value("${ce.spokes.psp.endpoint:}")
    private String endpoint;

    @Value("${ce.spokes.psp.credential-ref:}")
    private String credentialRef;

    @Value("${ce.spokes.psp.transport-wired:false}")
    private boolean transportWired;

    @Value("${ce.spokes.psp.timeout-ms:2500}")
    private long timeoutMs;

    public boolean isLive() {
        return mode != null && "live".equalsIgnoreCase(mode.trim()) && transportWired;
    }

    public Map<String, Object> attempt(String attemptNo, PaymentIntent intent, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("attemptNo", attemptNo);
        body.put("intentNo", intent.getIntentNo());
        body.put("paymentNo", intent.getPaymentNo());
        body.put("orderNo", intent.getOrderNo());
        body.put("quoteNo", intent.getQuoteNo());
        body.put("amount", intent.getAmount());
        body.put("currency", intent.getCurrency());
        body.put("channel", intent.getChannel());
        body.put("paymentMethod", intent.getPaymentMethod());
        body.put("merchantId", intent.getMerchantId());
        if (idempotencyKey != null && !idempotencyKey.isBlank()) body.put("idempotencyKey", idempotencyKey);
        return post("/payments", body, idempotencyKey);
    }

    public Map<String, Object> query(String providerReference) {
        if (providerReference == null || providerReference.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "providerReference is required for PSP query");
        }
        return get("/payments/" + encode(providerReference));
    }

    public Map<String, Object> refund(String refundNo, Payment payment, String paymentNo,
                                      BigDecimal amount, String currency, String reason, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("refundNo", refundNo);
        body.put("paymentNo", paymentNo != null ? paymentNo : payment.getPaymentNo());
        body.put("amount", amount);
        body.put("currency", currency != null ? currency : payment.getCurrency());
        body.put("reason", reason);
        body.put("channel", payment.getChannel());
        body.put("paymentMethod", payment.getPaymentMethod());
        if (idempotencyKey != null && !idempotencyKey.isBlank()) body.put("idempotencyKey", idempotencyKey);
        return post("/refunds", body, idempotencyKey);
    }

    public Map<String, Object> queryRefund(String refundNo, String providerReference) {
        if (providerReference == null || providerReference.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "providerReference is required for PSP refund query");
        }
        return get("/refunds/" + encode(providerReference));
    }

    private Map<String, Object> post(String path, Map<String, Object> body, String idempotencyKey) {
        return execute("POST", path, body, idempotencyKey);
    }

    private Map<String, Object> get(String path) {
        return execute("GET", path, null, null);
    }

    private Map<String, Object> execute(String method, String path, Map<String, Object> body, String idempotencyKey) {
        if (!isLive()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP live HTTP transport is not enabled (mode=live and transport-wired=true required)");
        }
        if (endpoint == null || endpoint.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP live endpoint is not configured: ce.spokes.psp.endpoint");
        }
        String credential = resolveCredential(credentialRef);
        if (credential == null || credential.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP live credential reference could not be resolved: " + credentialRef);
        }
        String base = endpoint.replaceAll("/+$", "");
        String url = base + (path.startsWith("/") ? path : "/" + path);
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + credential);
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                builder.header("Idempotency-Key", idempotencyKey.trim());
            }
            String traceparent = TraceContext.traceparent();
            if (traceparent != null) builder.header("traceparent", traceparent);
            if ("POST".equals(method)) {
                String json = objectMapper.writeValueAsString(body == null ? Map.of() : body);
                builder.header("Content-Type", "application/json");
                builder.POST(HttpRequest.BodyPublishers.ofString(json));
            } else {
                builder.GET();
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return parse(response.body());
            }
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP endpoint returned HTTP " + response.statusCode() + " for " + path);
        } catch (HttpTimeoutException e) {
            Map<String, Object> timeout = new LinkedHashMap<>();
            timeout.put("status", "UNKNOWN");
            timeout.put("responseCode", "TIMEOUT");
            timeout.put("message", "PSP request timed out; outcome is UNKNOWN — query the original reference");
            return timeout;
        } catch (DcException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "PSP request interrupted");
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP transport failed: " + e.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String raw) {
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
            Map<String, Object> out = new LinkedHashMap<>();
            if (parsed instanceof List<?> list) out.put("items", list);
            else out.put("value", parsed);
            return out;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "PSP returned malformed JSON");
        }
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

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
