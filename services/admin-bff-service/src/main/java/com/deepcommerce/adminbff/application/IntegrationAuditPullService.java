package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.common.web.client.RuntimeContractClient;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Pull-based bridge from Integration Runtime governance audit events into Admin BFF's unified
 * admin_audit_logs ledger. Direction is strictly Admin BFF -> Integration Runtime; the runtime
 * never calls back into the BFF. Deduplicated by entityType + entityId + action + traceId + tenant.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationAuditPullService {

    /** Typed event projection from Integration Runtime audit pull endpoint. */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record IntegrationAuditEvent(
            Long id, String tenantId, String workspaceId, String operator, String action,
            String entityType, String entityId, String result, String traceId,
            String beforeSnapshot, String afterSnapshot, String requestPath, String createdAt) {
    }

    private final AuditLogRepository auditLogRepository;
    private final AuditService auditService;

    @Value("${ce.admin.integration-audit.pull-enabled:true}")
    private boolean pullEnabled = true;

    @Value("${ce.admin.integration-audit.timeout-ms:800}")
    private long timeoutMs = 800;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationUrl = "http://integration-runtime:8080";

    @Value("${ce.internal.service-token:}")
    private String internalToken;

    public int pullNow() {
        if (!pullEnabled || internalToken == null || internalToken.isBlank()
                || integrationUrl == null || integrationUrl.isBlank()) {
            return 0;
        }
        try {
            String base = integrationUrl.replaceAll("/+$", "");
            List<IntegrationAuditEvent> events = RuntimeContractClient.get(
                base + "/internal/integrations/audit-events?limit=200",
                Map.of("X-Internal-Service-Token", internalToken, "Accept", "application/json"),
                Duration.ofMillis(Math.max(timeoutMs, 100)),
                new TypeReference<List<IntegrationAuditEvent>>() {});
            if (events == null || events.isEmpty()) {
                return 0;
            }
            int imported = 0;
            for (IntegrationAuditEvent event : events) {
                if (event == null) continue;
                String entityType = fallback(event.entityType(), "CONNECTOR_BINDING");
                String entityId = fallback(event.entityId(), "-");
                String action = fallback(event.action(), "UNKNOWN");
                String tenantId = fallback(event.tenantId(), "unknown");
                String traceId = fallback(event.traceId(), "integration-audit-" + (event.id() == null ? "0" : event.id()));
                if (auditLogRepository.existsByEntityTypeAndEntityIdAndActionAndTraceIdAndTenantId(
                        entityType, entityId, action, traceId, tenantId)) {
                    continue;
                }
                AuditLog entry = new AuditLog();
                entry.setEntityType(entityType);
                entry.setEntityId(entityId);
                entry.setAction(action);
                entry.setOperator(fallback(event.operator(), "system"));
                entry.setResult(fallback(event.result(), "SUCCESS"));
                entry.setTraceId(traceId);
                entry.setTenantId(tenantId);
                entry.setWorkspaceId(blankToNull(event.workspaceId()));
                entry.setRequestPath(fallback(event.requestPath(), "integration-runtime:" + action));
                entry.setBeforeSnapshot(blankToNull(event.beforeSnapshot()));
                entry.setAfterSnapshot(blankToNull(event.afterSnapshot()));
                auditService.record(entry);
                imported++;
            }
            return imported;
        } catch (Exception e) {
            log.debug("Integration audit pull skipped: {}", e.getMessage());
            return 0;
        }
    }

    private static String fallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
