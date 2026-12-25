package com.deepcommerce.common.web.security;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fail-closed high-risk approval gate used by domain runtimes before executing sensitive
 * operations (refunds, policy activation/rollback, adapter switch, inventory adjustment,
 * fapiao red-flush). Enforcement is opt-in via ce.high-risk-approval.enforcement-enabled
 * (default false); when enabled it calls admin-bff's internal approval check and rejects
 * with APPROVAL_REQUIRED unless an independent approved request exists.
 */
public final class HighRiskApprovalClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HighRiskApprovalClient() {}

    public static void requireApproved(Environment environment, String actionType,
                                       String targetType, String targetId, BigDecimal amount) {
        if (environment == null || !enforcementEnabled(environment)) {
            return;
        }
        String baseUrl = firstNonBlank(
            environment.getProperty("ce.admin.url"),
            environment.getProperty("CE_ADMIN_BFF_URL"),
            environment.getProperty("ce.admin-bff.url"),
            environment.getProperty("ce.identity.myaccess.admin-bff-url"),
            environment.getProperty("service.admin-bff.url"));
        String token = firstNonBlank(
            environment.getProperty("ce.internal.service-token"),
            environment.getProperty("CE_INTERNAL_SERVICE_TOKEN"),
            environment.getProperty("ce.admin.internal.service-token"));
        if (baseUrl == null || token == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "High-risk approval enforcement is enabled but admin-bff URL/token is not configured (fail-closed)");
        }
        if (actionType == null || targetType == null || targetId == null) {
            throw new DcException(DcErrorCode.FORBIDDEN, "APPROVAL_REQUIRED: high-risk target is missing");
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("actionType", actionType);
            body.put("targetType", targetType);
            body.put("targetId", targetId);
            if (amount != null) body.put("amount", amount);
            String json = MAPPER.writeValueAsString(body);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-CE-Internal-Token", token);
            headers.put("Content-Type", "application/json");
            String traceId = TraceContext.getTraceId().orElse(null);
            if (traceId != null) headers.put(TraceContext.TRACE_ID_HEADER, traceId);
            InternalHttpClient.Response response = InternalHttpClient.postJson(
                baseUrl.replaceAll("/+$", "") + "/admin/api/v1/internal/high-risk-approvals/check",
                json, headers, Duration.ofMillis(1500));
            if (response.status() < 200 || response.status() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "High-risk approval check failed with HTTP " + response.status());
            }
            JsonNode root = MAPPER.readTree(response.body() == null || response.body().isBlank()
                ? "{}" : response.body());
            JsonNode data = root.has("data") && !root.path("data").isMissingNode() ? root.path("data") : root;
            if (!data.path("approved").asBoolean(false)) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "APPROVAL_REQUIRED: independent approval required for " + actionType
                        + " on " + targetType + ":" + targetId);
            }
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "High-risk approval check failed: " + e.getClass().getSimpleName());
        }
    }

    public static boolean enforcementEnabled(Environment environment) {
        if (environment == null) return false;
        String value = firstNonBlank(
            environment.getProperty("ce.high-risk-approval.enforcement-enabled"),
            environment.getProperty("CE_HIGH_RISK_APPROVAL_ENFORCEMENT_ENABLED"),
            environment.getProperty("ce.admin.high-risk-approval.enforcement-enabled"));
        return "true".equalsIgnoreCase(value);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }
}
