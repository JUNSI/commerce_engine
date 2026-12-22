package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Durable local audit store for Integration Runtime governance events. Events are appended
 * to integration_audit_events in the Integration Runtime database and pulled by Admin BFF
 * into the unified audit ledger, keeping the dependency direction BFF -> Runtime only.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IntegrationAuditBridge {

    private final IntegrationAuditEventRepository repository;

    public void record(String tenantId, String workspaceId, String operator, String action,
                       String entityType, String entityId, String result, String traceId,
                       String beforeSnapshot, String afterSnapshot) {
        try {
            IntegrationAuditEvent event = new IntegrationAuditEvent();
            event.setTenantId(tenantId == null || tenantId.isBlank() ? "unknown" : tenantId);
            event.setWorkspaceId(workspaceId);
            event.setOperator(operator == null || operator.isBlank() ? "system" : operator);
            event.setAction(action);
            event.setEntityType(entityType);
            event.setEntityId(entityId == null || entityId.isBlank() ? "-" : entityId);
            event.setResult(result == null || result.isBlank() ? "SUCCESS" : result);
            event.setTraceId(traceId);
            event.setBeforeSnapshot(truncate(beforeSnapshot));
            event.setAfterSnapshot(truncate(afterSnapshot));
            event.setRequestPath("integration-runtime:" + action);
            event.setCreatedAt(LocalDateTime.now());
            repository.save(event);
        } catch (Exception e) {
            log.warn("[IntegrationAudit] Failed to append local audit event {}: {}", action, e.getMessage());
        }
    }

    public List<Map<String, Object>> recentEvents(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        List<IntegrationAuditEvent> rows = new ArrayList<>(repository.findTop200ByOrderByIdDesc());
        java.util.Collections.reverse(rows);
        int from = Math.max(0, rows.size() - safeLimit);
        List<Map<String, Object>> out = new ArrayList<>();
        for (IntegrationAuditEvent row : rows.subList(from, rows.size())) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", row.getId());
            view.put("tenantId", row.getTenantId());
            view.put("workspaceId", row.getWorkspaceId());
            view.put("operator", row.getOperator());
            view.put("action", row.getAction());
            view.put("entityType", row.getEntityType());
            view.put("entityId", row.getEntityId());
            view.put("result", row.getResult());
            view.put("traceId", row.getTraceId());
            view.put("beforeSnapshot", row.getBeforeSnapshot());
            view.put("afterSnapshot", row.getAfterSnapshot());
            view.put("requestPath", row.getRequestPath());
            view.put("createdAt", row.getCreatedAt() == null ? null : row.getCreatedAt().toString());
            out.add(view);
        }
        return out;
    }

    private static String truncate(String value) {
        if (value == null) return null;
        return value.length() <= 4000 ? value : value.substring(0, 4000);
    }
}
