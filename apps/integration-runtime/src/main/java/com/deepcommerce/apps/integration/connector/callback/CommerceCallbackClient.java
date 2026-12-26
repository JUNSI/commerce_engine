package com.deepcommerce.apps.integration.connector.callback;

import com.deepcommerce.apps.integration.connector.spoke.InternalServiceTokenIssuer;
import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Forwards verified inbound callbacks to Commerce Runtime using a short-lived service JWT.
 * Fail-closed when commerce URL/token configuration is unavailable.
 */
@Component
@RequiredArgsConstructor
public class CommerceCallbackClient {

    private final InternalServiceTokenIssuer tokenIssuer;
    private final ObjectMapper objectMapper;

    @Value("${ce.commerce.url:}")
    private String commerceUrl;

    @Value("${ce.internal.callback.timeout-ms:2500}")
    private long timeoutMs;

    public Map<String, Object> forwardOmsCallback(String provider, String eventId, String tenantId,
                                                  String maisonId, String marketId, String sellingEntityId,
                                                  String rawBody) {
        if (commerceUrl == null || commerceUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "ce.commerce.url is not configured; cannot forward OMS callback");
        }
        String bearer = tokenIssuer.issueBearer(tenantId, "commerce-api", "order:write", "ops",
            "integration-runtime-callback");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", bearer);
        headers.put("X-CE-Tenant-Id", tenantId);
        if (maisonId != null && !maisonId.isBlank()) headers.put("X-CE-Maison-Id", maisonId);
        if (marketId != null && !marketId.isBlank()) headers.put("X-CE-Market-Id", marketId);
        if (sellingEntityId != null && !sellingEntityId.isBlank()) headers.put("X-CE-Selling-Entity-Id", sellingEntityId);
        headers.put("X-CE-Provider", provider == null ? "" : provider);
        headers.put("X-CE-Event-Id", eventId);
        headers.put("X-CE-Callback-Source", "integration-runtime");
        headers.put("Idempotency-Key", "oms-callback:" + eventId);
        String traceId = TraceContext.getTraceId().orElse(null);
        if (traceId != null) headers.put(TraceContext.TRACE_ID_HEADER, traceId);
        String url = commerceUrl.replaceAll("/+$", "") + "/callbacks/oms/" + (provider == null || provider.isBlank() ? "default" : provider);
        InternalHttpClient.Response response;
        try {
            response = InternalHttpClient.postJson(url, rawBody == null ? "{}" : rawBody, headers,
                Duration.ofMillis(Math.max(timeoutMs, 100)));
        } catch (InternalHttpClient.InternalHttpException e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Commerce Runtime callback forward failed: " + (e.isTimeout() ? "timeout" : e.getMessage()));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Commerce Runtime callback forward failed: " + e.getClass().getSimpleName());
        }
        if (response.status() < 200 || response.status() >= 300) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Commerce Runtime rejected OMS callback with HTTP " + response.status()
                    + ": " + truncate(response.body(), 200));
        }
        try {
            Map<?, ?> parsed = objectMapper.readValue(response.body() == null ? "{}" : response.body(), Map.class);
            Object data = parsed.get("data");
            if (data instanceof Map<?, ?> map) {
                Map<String, Object> out = new LinkedHashMap<>();
                map.forEach((k, v) -> out.put(String.valueOf(k), v));
                return out;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            parsed.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Commerce Runtime callback response was not valid JSON");
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
