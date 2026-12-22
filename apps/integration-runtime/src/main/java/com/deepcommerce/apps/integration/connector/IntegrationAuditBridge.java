package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Best-effort bridge that appends integration governance events into Admin BFF's unified
 * audit ledger (/internal/audit/events). Failures are logged and never roll back the local
 * governance transaction; MessageAudit and SIEM remain the local audit source.
 */
@Slf4j
@Component
public class IntegrationAuditBridge {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${ce.integration.audit.admin-bff-url:}")
    private String adminBffUrl;

    @Value("${ce.internal.service-token:}")
    private String internalToken;

    public void record(String tenantId, String workspaceId, String operator, String action,
                       String entityType, String entityId, String result, String traceId,
                       String beforeSnapshot, String afterSnapshot) {
        if (adminBffUrl == null || adminBffUrl.isBlank()
                || internalToken == null || internalToken.isBlank()) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tenantId", tenantId);
            payload.put("workspaceId", workspaceId);
            payload.put("operator", operator == null || operator.isBlank() ? "system" : operator);
            payload.put("action", action);
            payload.put("entityType", entityType);
            payload.put("entityId", entityId);
            payload.put("result", result);
            payload.put("traceId", traceId);
            payload.put("requestPath", "integration-runtime:" + action);
            if (beforeSnapshot != null) payload.put("beforeSnapshot", beforeSnapshot);
            if (afterSnapshot != null) payload.put("afterSnapshot", afterSnapshot);
            String base = adminBffUrl.replaceAll("/+$", "");
            InternalHttpClient.postJson(base + "/internal/audit/events", MAPPER.writeValueAsString(payload),
                Map.of("X-Internal-Service-Token", internalToken, "Accept", "application/json"),
                Duration.ofMillis(800));
        } catch (Exception e) {
            log.warn("[IntegrationAudit] Failed to forward audit event {} to Admin BFF: {}", action, e.getMessage());
        }
    }
}
