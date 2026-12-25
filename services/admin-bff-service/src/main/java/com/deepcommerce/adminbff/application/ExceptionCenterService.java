package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.PendingEvent;
import com.deepcommerce.adminbff.domain.adapter.PendingEventRepository;
import com.deepcommerce.adminbff.domain.approval.HighRiskApproval;
import com.deepcommerce.adminbff.domain.approval.HighRiskApprovalRepository;
import com.deepcommerce.adminbff.domain.reconciliation.ReconciliationWorkItem;
import com.deepcommerce.adminbff.domain.reconciliation.ReconciliationWorkItemRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D-05 exception operations workbench backend: aggregates real DLQ, reconciliation,
 * pending event, notification failure, sync failure, carrier anomaly and high-risk approval
 * exceptions; dispatches permitted remediation actions to owning runtimes with audit.
 * Unavailable sources are reported explicitly instead of fabricating data.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExceptionCenterService {

    private final DeadLetterRepository deadLetterRepository;
    private final ReconciliationWorkItemRepository workItemRepository;
    private final PendingEventRepository pendingEventRepository;
    private final HighRiskApprovalRepository approvalRepository;
    private final DlqAdminService dlqAdminService;
    private final ReconciliationCenterService reconciliationCenterService;
    private final HighRiskApprovalService highRiskApprovalService;
    private final AuditService auditService;
    private final WebClient.Builder webClientBuilder;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationUrl;

    @Value("${service.management.url:http://management-runtime:8080}")
    private String managementUrl;

    @Value("${ce.admin.exceptions.timeout-ms:2000}")
    private long timeoutMs;

    @Transactional(readOnly = true)
    public Map<String, Object> list(String type, String status, int page, int size, boolean includeResolved) {
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> sources = new LinkedHashMap<>();
        String typeFilter = type == null || type.isBlank() ? null : type.trim().toUpperCase(Locale.ROOT);
        String statusFilter = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);

        // DLQ (source: admin-bff shared dead letter ledger)
        try {
            for (DeadLetterEvent event : deadLetterRepository.findAll()) {
                if (!includeResolved && event.getResolvedAt() != null) continue;
                Map<String, Object> row = baseItem("DLQ", "DLQ-" + event.getId(),
                    event.getResolvedAt() == null ? "OPEN" : "RESOLVED", "HIGH",
                    "Dead-letter event " + event.getEventType(), event.getEventId(),
                    null, event.getErrorMessage(), event.getCreatedAt());
                row.put("sourceId", event.getId());
                row.put("retryCount", event.getRetryCount());
                row.put("eventType", event.getEventType());
                row.put("availableActions", List.of("replay", "skip", "manual"));
                items.add(row);
            }
            sources.put("dlq", Map.of("available", true, "count", deadLetterRepository.countByResolvedAtIsNull()));
        } catch (Exception e) {
            sources.put("dlq", Map.of("available", false, "error", e.getClass().getSimpleName()));
        }

        // Reconciliation work items
        try {
            String tenantId = currentTenant();
            List<ReconciliationWorkItem> workItems = tenantId == null ? List.of()
                : workItemRepository.findByTenantIdOrderByCreatedAtDesc(tenantId);
            for (ReconciliationWorkItem item : workItems) {
                if (!includeResolved && !List.of("OPEN", "IN_PROGRESS", "RETRYING").contains(item.getStatus())) continue;
                Map<String, Object> row = baseItem("RECONCILIATION", item.getWorkItemNo(), item.getStatus(),
                    item.getSeverity() == null ? "MEDIUM" : item.getSeverity(),
                    item.getDomain() + " " + item.getDiscrepancyType(), item.getExternalRef(),
                    item.getOrderNo(), item.getReason(), item.getCreatedAt());
                row.put("sourceId", item.getId());
                row.put("domain", item.getDomain());
                row.put("discrepancyType", item.getDiscrepancyType());
                row.put("availableActions", List.of("retry", "ignore", "close"));
                items.add(row);
            }
            sources.put("reconciliation", Map.of("available", true, "count", workItems.size()));
        } catch (Exception e) {
            sources.put("reconciliation", Map.of("available", false, "error", e.getClass().getSimpleName()));
        }

        // Pending events (failed/retrying)
        try {
            List<Map<String, Object>> pendingRows = new ArrayList<>();
            for (PendingEvent event : pendingEventRepository.findAll()) {
                if (!List.of("FAILED", "RETRYING").contains(String.valueOf(event.getStatus()))) continue;
                if (!includeResolved && "RESOLVED".equals(event.getStatus())) continue;
                Map<String, Object> row = baseItem("PENDING_EVENT", "PE-" + event.getId(),
                    String.valueOf(event.getStatus()), "MEDIUM",
                    "Pending event " + event.getEventType(), String.valueOf(event.getId()),
                    null, event.getFailureReason(), event.getCreatedAt());
                row.put("sourceId", event.getId());
                row.put("eventType", event.getEventType());
                row.put("retryCount", event.getRetryCount());
                row.put("availableActions", List.of("retry_http", "cancel_http"));
                items.add(row);
                pendingRows.add(row);
            }
            sources.put("pendingEvents", Map.of("available", true, "count", pendingRows.size()));
        } catch (Exception e) {
            sources.put("pendingEvents", Map.of("available", false, "error", e.getClass().getSimpleName()));
        }

        // High-risk approvals pending/expired and anomalies
        try {
            List<HighRiskApproval> approvals = approvalRepository.findAll();
            int openApprovals = 0;
            for (HighRiskApproval approval : approvals) {
                if (!List.of("PENDING", "EXPIRED").contains(approval.getStatus())) continue;
                openApprovals++;
                Map<String, Object> row = baseItem("HIGH_RISK_APPROVAL", approval.getRequestNo(),
                    approval.getStatus(), "PENDING".equals(approval.getStatus()) ? "MEDIUM" : "LOW",
                    "High-risk " + approval.getActionType() + " on " + approval.getTargetType() + ":" + approval.getTargetId(),
                    approval.getTargetId(), null, approval.getReason(), approval.getRequestedAt());
                row.put("sourceId", approval.getId());
                row.put("actionType", approval.getActionType());
                row.put("availableActions", "PENDING".equals(approval.getStatus())
                    ? List.of("expire") : List.of());
                items.add(row);
            }
            sources.put("highRiskApprovals", Map.of("available", true, "count", openApprovals));
        } catch (Exception e) {
            sources.put("highRiskApprovals", Map.of("available", false, "error", e.getClass().getSimpleName()));
        }

        // Sync failures/stale checkpoints
        Map<String, Object> sync = safeGet(integrationUrl, "/api/v1/integrations/sync/status");
        if (Boolean.TRUE.equals(sync.get("available"))) {
            List<Map<String, Object>> cps = asList(sync.get("data") instanceof Map<?, ?> m ? m.get("checkpoints") : null);
            int count = 0;
            for (Map<String, Object> cp : cps) {
                if (!Boolean.TRUE.equals(cp.get("stale")) && !"FAILED".equalsIgnoreCase(String.valueOf(cp.get("status")))) continue;
                count++;
                String syncKey = String.valueOf(cp.get("syncKey"));
                Map<String, Object> row = baseItem("SYNC_FAILURE", "SYNC-" + syncKey, "STALE", "HIGH",
                    "Sync " + syncKey + " failed or stale", syncKey, null,
                    cp.get("lastError") == null ? "stale=true" : String.valueOf(cp.get("lastError")),
                    null);
                row.put("sourceId", syncKey);
                row.put("syncKey", syncKey);
                row.put("availableActions", List.of("rerun"));
                items.add(row);
            }
            sources.put("sync", Map.of("available", true, "count", count));
        } else {
            sources.put("sync", Map.of("available", false, "error", String.valueOf(sync.get("error"))));
        }

        // Notification failures
        Map<String, Object> notif = safeGet(managementUrl, "/api/v1/notifications/ops/failed");
        if (Boolean.TRUE.equals(notif.get("available"))) {
            List<Map<String, Object>> rows = asList(notif.get("data"));
            for (Map<String, Object> n : rows) {
                String no = String.valueOf(n.get("notificationNo"));
                Map<String, Object> row = baseItem("NOTIFICATION_FAILED", no, "FAILED", "MEDIUM",
                    "Notification delivery failed", no, String.valueOf(n.get("referenceNo")),
                    String.valueOf(n.get("failureReason")), null);
                row.put("sourceId", no);
                row.put("channel", n.get("channel"));
                row.put("recipientMasked", n.get("recipientMasked"));
                row.put("availableActions", List.of("retry_notification"));
                items.add(row);
            }
            sources.put("notifications", Map.of("available", true, "count", rows.size()));
        } else {
            sources.put("notifications", Map.of("available", false, "error", String.valueOf(notif.get("error"))));
        }

        // Carrier tracking anomalies
        Map<String, Object> carrier = safeGet(integrationUrl, "/api/v1/integrations/carrier/anomalies");
        if (Boolean.TRUE.equals(carrier.get("available"))) {
            List<Map<String, Object>> rows = asList(carrier.get("data") instanceof Map<?, ?> m ? m.get("data") : null);
            for (Map<String, Object> c : rows) {
                String trackingNo = String.valueOf(c.get("trackingNo"));
                Map<String, Object> row = baseItem("CARRIER_ANOMALY", "CARRIER-" + c.get("id"),
                    "OPEN", "HIGH", "Carrier anomaly " + c.get("status"), trackingNo,
                    c.get("orderNo") == null ? null : String.valueOf(c.get("orderNo")),
                    String.valueOf(c.get("anomalyReason")), null);
                row.put("sourceId", c.get("id"));
                row.put("trackingNo", trackingNo);
                row.put("status", c.get("status"));
                row.put("availableActions", List.of());
                items.add(row);
            }
            sources.put("carrierAnomalies", Map.of("available", true, "count", rows.size()));
        } else {
            sources.put("carrierAnomalies", Map.of("available", false, "error", String.valueOf(carrier.get("error"))));
        }

        List<Map<String, Object>> filtered = items.stream()
            .filter(i -> typeFilter == null || typeFilter.equals(i.get("type")))
            .filter(i -> statusFilter == null || statusFilter.equals(String.valueOf(i.get("status")).toUpperCase(Locale.ROOT)))
            .sorted((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))))
            .toList();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int from = Math.min(safePage * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", filtered.subList(from, to));
        out.put("total", filtered.size());
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("hasNext", to < filtered.size());
        out.put("sources", sources);
        out.put("generatedAt", LocalDateTime.now());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        Map<String, Object> page = list(null, null, 0, 500, false);
        Map<String, Long> byType = new LinkedHashMap<>();
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) page.get("data");
        for (Map<String, Object> row : rows) {
            byType.merge(String.valueOf(row.get("type")), 1L, Long::sum);
            bySeverity.merge(String.valueOf(row.get("severity")), 1L, Long::sum);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", rows.size());
        out.put("byType", byType);
        out.put("bySeverity", bySeverity);
        out.put("sources", page.get("sources"));
        out.put("generatedAt", LocalDateTime.now());
        return out;
    }

    @Transactional
    public Map<String, Object> act(String type, String id, String action, String reason) {
        if (type == null || id == null || action == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "type, id and action are required");
        }
        String normalizedType = type.trim().toUpperCase(Locale.ROOT);
        String normalizedAction = action.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> result = new LinkedHashMap<>();
        switch (normalizedType) {
            case "DLQ" -> {
                Long eventId = parseLong(id.replace("DLQ-", ""), "DLQ id");
                result = switch (normalizedAction) {
                    case "replay" -> dlqAdminService.replay(eventId);
                    case "skip" -> dlqAdminService.skip(eventId, reason);
                    case "manual" -> dlqAdminService.markManual(eventId, reason);
                    default -> throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Unsupported DLQ action: " + action);
                };
            }
            case "RECONCILIATION" -> {
                Long workItemId = parseWorkItemId(id);
                result = switch (normalizedAction) {
                    case "retry" -> reconciliationCenterService.retry(workItemId);
                    case "ignore" -> reconciliationCenterService.ignore(workItemId, reason);
                    case "close" -> reconciliationCenterService.close(workItemId, reason);
                    default -> throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Unsupported reconciliation action: " + action);
                };
            }
            case "NOTIFICATION_FAILED" -> {
                if (!"retry_notification".equals(normalizedAction) && !"retry".equals(normalizedAction)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported notification action: " + action);
                }
                result = safePost(managementUrl, "/api/v1/notifications/ops/retry/" + encode(id), Map.of());
            }
            case "SYNC_FAILURE" -> {
                if (!"rerun".equals(normalizedAction)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported sync action: " + action);
                }
                result = safePost(integrationUrl, "/api/v1/integrations/sync/" + encode(id) + "/run",
                    Map.of("mode", "backfill"));
                if (result.get("_available") != null && Boolean.FALSE.equals(result.get("_available"))) {
                    throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                        "Sync rerun failed: " + result.get("error"));
                }
            }
            case "PENDING_EVENT" -> {
                Long eventId = parseLong(id.replace("PE-", ""), "pending event id");
                PendingEvent event = pendingEventRepository.findById(eventId)
                    .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Pending event not found: " + id));
                if ("retry_http".equals(normalizedAction) || "retry".equals(normalizedAction)) {
                    event.setRetryCount((event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1);
                    event.setNextRetryAt(LocalDateTime.now().plusSeconds(30));
                    event.setStatus("RETRYING");
                } else if ("cancel_http".equals(normalizedAction) || "cancel".equals(normalizedAction)) {
                    event.setStatus("CANCELLED");
                    event.setResolvedAt(LocalDateTime.now());
                } else {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported pending event action: " + action);
                }
                event = pendingEventRepository.save(event);
                result = Map.of("id", event.getId(), "status", event.getStatus(),
                    "retryCount", event.getRetryCount() == null ? 0 : event.getRetryCount());
            }
            case "HIGH_RISK_APPROVAL" -> {
                if (!"expire".equals(normalizedAction)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported high-risk action: " + action);
                }
                result = Map.of("expired", highRiskApprovalService.expireDue());
            }
            default -> throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported exception type: " + type);
        }
        auditService.recordAction("EXCEPTION_ACTION", normalizedType + ":" + id, normalizedAction.toUpperCase(Locale.ROOT),
            actor(), "SUCCESS", null, "reason=" + (reason == null ? "" : reason));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", normalizedType);
        out.put("id", id);
        out.put("action", normalizedAction);
        out.put("result", result);
        out.put("actedBy", actor());
        out.put("actedAt", LocalDateTime.now());
        return out;
    }

    private Long parseWorkItemId(String id) {
        if (id.matches("^\\d+$")) return Long.parseLong(id);
        return workItemRepository.findByWorkItemNo(id)
            .map(ReconciliationWorkItem::getId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Work item not found: " + id));
    }

    private Long parseLong(String value, String field) {
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new DcException(DcErrorCode.INVALID_REQUEST, field + " must be numeric"); }
    }

    private Map<String, Object> baseItem(String type, String id, String status, String severity, String title,
                                         String externalRef, String orderNo, String detail, Object createdAt) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("type", type);
        row.put("status", status);
        row.put("severity", severity);
        row.put("title", title);
        row.put("externalRef", externalRef);
        row.put("orderNo", orderNo);
        row.put("detail", detail);
        row.put("createdAt", createdAt);
        row.put("traceQuery", "/admin/api/v1/traces?orderNo=" + (orderNo == null ? "" : encode(orderNo)));
        return row;
    }

    private Map<String, Object> safeGet(String baseUrl, String path) {
        try {
            Map<?, ?> response = webClientBuilder.baseUrl(baseUrl).build().get().uri(path)
                .retrieve().bodyToMono(Map.class)
                .block(Duration.ofMillis(Math.max(timeoutMs, 200)));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            if (response == null) {
                out.put("data", null);
            } else if (response.containsKey("data")) {
                out.put("data", response.get("data"));
            } else {
                Map<String, Object> cast = new LinkedHashMap<>();
                response.forEach((k, v) -> cast.put(String.valueOf(k), v));
                out.put("data", cast);
            }
            return out;
        } catch (Exception e) {
            return Map.of("available", false, "error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private Map<String, Object> safePost(String baseUrl, String path, Object body) {
        try {
            Map<?, ?> response = webClientBuilder.baseUrl(baseUrl).build().post().uri(path)
                .bodyValue(body == null ? Map.of() : body)
                .retrieve().bodyToMono(Map.class)
                .block(Duration.ofMillis(Math.max(timeoutMs, 200)));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("_available", true);
            if (response != null && response.containsKey("data")) out.put("data", response.get("data"));
            else out.put("data", response);
            return out;
        } catch (Exception e) {
            return Map.of("_available", false, "error", e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asList(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    map.forEach((k, v) -> row.put(String.valueOf(k), v));
                    out.add(row);
                }
            }
        }
        return out;
    }

    private String currentTenant() {
        UserContext ctx = UserContext.get();
        return ctx == null ? null : ctx.getTenantId();
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value, java.nio.charset.StandardCharsets.UTF_8)
            .replace("+", "%20");
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return "system";
        if (ctx.getUsername() != null && !ctx.getUsername().isBlank()) return ctx.getUsername();
        return ctx.getUserId() == null ? "system" : ctx.getUserId();
    }
}
