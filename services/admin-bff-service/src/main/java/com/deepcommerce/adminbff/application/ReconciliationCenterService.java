package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.reconciliation.ReconciliationWorkItem;
import com.deepcommerce.adminbff.domain.reconciliation.ReconciliationWorkItemRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * A-07 unified reconciliation center: runs cross-domain reconciliation (inventory, payment,
 * marketplace settlement, fapiao, notification, OCP sync), persists discrepancy work items
 * with dedupe, and manages retry/ignore/close lifecycle with audit and export.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationCenterService {

    private static final List<String> ACTIVE_STATUSES = List.of("OPEN", "IN_PROGRESS", "RETRYING");

    private final ReconciliationWorkItemRepository repository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final WebClient.Builder webClientBuilder;

    @Value("${service.order.url:http://commerce-runtime:8080}")
    private String commerceUrl;

    @Value("${service.payment.url:http://payment-runtime:8080}")
    private String paymentUrl;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationUrl;

    @Value("${service.management.url:http://management-runtime:8080}")
    private String managementUrl;

    @Value("${ce.admin.reconciliation.timeout-ms:3000}")
    private long timeoutMs;

    @Transactional
    public Map<String, Object> run(String domain, Map<String, Object> body) {
        String tenantId = requireTenant();
        String maisonId = effectiveMaison();
        String normalized = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "inventory" -> runInventory(tenantId, maisonId, body);
            case "payment" -> runPayment(tenantId, maisonId);
            case "marketplace" -> runMarketplace(tenantId, maisonId);
            case "fapiao" -> runFapiao(tenantId, maisonId);
            case "notification" -> runNotification(tenantId, maisonId);
            case "sync" -> runSync(tenantId, maisonId);
            default -> throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Unsupported reconciliation domain: " + domain
                    + " (supported: inventory, payment, marketplace, fapiao, notification, sync)");
        };
    }

    private Map<String, Object> runInventory(String tenantId, String maisonId, Map<String, Object> body) {
        Map<String, Object> request = body == null ? Map.of() : body;
        Map<String, Object> response = post(commerceUrl, "/api/v1/inventory/reservations/reconcile", request);
        List<Map<String, Object>> discrepancies = list(response.get("discrepancies"));
        int created = 0, existing = 0;
        for (Map<String, Object> diff : discrepancies) {
            String reservationNo = text(diff.get("reservationNo"));
            String orderNo = text(diff.get("orderNo"));
            String type = text(diff.get("reason"));
            String ref = firstNonBlank(reservationNo, orderNo, "inventory");
            WorkResult result = createIfAbsent(tenantId, maisonId, "INVENTORY", "inventory-reconcile",
                ref, orderNo, type == null ? "STATUS_MISMATCH" : type, "HIGH", diff);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "INVENTORY");
        out.put("checked", response.get("checked"));
        out.put("matched", response.get("matched"));
        out.put("discrepancies", discrepancies.size());
        out.put("created", created);
        out.put("existing", existing);
        out.put("traceId", com.deepcommerce.platform.trace.TraceContext.getTraceId().orElse(null));
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "INVENTORY", "SUCCESS", "discrepancies=" + discrepancies.size() + ";created=" + created);
        return out;
    }

    private Map<String, Object> runPayment(String tenantId, String maisonId) {
        List<Map<String, Object>> records = new ArrayList<>();
        for (String status : List.of("DISCREPANCY", "UNMATCHED")) {
            Map<String, Object> response = get(paymentUrl,
                "/api/v1/reconciliation/records?page=0&size=200&status=" + status);
            records.addAll(list(response.get("content")));
        }
        int created = 0, existing = 0;
        for (Map<String, Object> record : records) {
            String ref = firstNonBlank(text(record.get("statementRef")), text(record.get("reconciliationNo")),
                text(record.get("orderNo")), "payment");
            String type = "UNMATCHED".equalsIgnoreCase(text(record.get("status"))) ? "MISSING" : "AMOUNT_OR_STATUS_MISMATCH";
            WorkResult result = createIfAbsent(tenantId, maisonId, "PAYMENT", "payment-reconcile",
                ref, text(record.get("orderNo")), type, "HIGH", record);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "PAYMENT");
        out.put("checked", records.size());
        out.put("discrepancies", records.size());
        out.put("created", created);
        out.put("existing", existing);
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "PAYMENT", "SUCCESS", "discrepancies=" + records.size() + ";created=" + created);
        return out;
    }

    private Map<String, Object> runMarketplace(String tenantId, String maisonId) {
        Map<String, Object> response = get(integrationUrl, "/api/v1/integrations/marketplace2/mirror/discrepancies");
        List<Map<String, Object>> rows = list(response.get("data"));
        int created = 0, existing = 0;
        for (Map<String, Object> row : rows) {
            String ref = firstNonBlank(text(row.get("externalId")), text(row.get("orderNo")), "marketplace");
            WorkResult result = createIfAbsent(tenantId, maisonId, "MARKETPLACE", "marketplace-settlement-reconcile",
                ref, text(row.get("orderNo")),
                firstNonBlank(text(row.get("discrepancyType")), "SETTLEMENT_AMOUNT_MISMATCH"),
                "HIGH", row);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "MARKETPLACE");
        out.put("checked", rows.size());
        out.put("discrepancies", rows.size());
        out.put("created", created);
        out.put("existing", existing);
        out.put("readOnly", true);
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "MARKETPLACE", "SUCCESS", "discrepancies=" + rows.size() + ";created=" + created);
        return out;
    }

    private Map<String, Object> runFapiao(String tenantId, String maisonId) {
        Map<String, Object> raw = get(integrationUrl, "/api/v1/integrations/fapiao/requests");
        List<Map<String, Object>> rows = list(raw.get("data"));
        int created = 0, existing = 0, checked = 0;
        for (Map<String, Object> row : rows) {
            String status = text(row.get("status"));
            if (!"ISSUE_FAILED".equalsIgnoreCase(status)) continue;
            checked++;
            String ref = firstNonBlank(text(row.get("requestNo")), text(row.get("orderNo")), "fapiao");
            WorkResult result = createIfAbsent(tenantId, maisonId, "FAPIAO", "fapiao-reconcile",
                ref, text(row.get("orderNo")), "FAPIAO_ISSUE_FAILED", "HIGH", row);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "FAPIAO");
        out.put("checked", checked);
        out.put("discrepancies", checked);
        out.put("created", created);
        out.put("existing", existing);
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "FAPIAO", "SUCCESS", "failed=" + checked + ";created=" + created);
        return out;
    }

    private Map<String, Object> runNotification(String tenantId, String maisonId) {
        Map<String, Object> raw = get(managementUrl, "/api/v1/notifications/ops/failed");
        List<Map<String, Object>> rows = list(raw.get("data"));
        int created = 0, existing = 0;
        for (Map<String, Object> row : rows) {
            String ref = firstNonBlank(text(row.get("notificationNo")), "notification");
            String type = text(row.get("providerStatus")) == null ? "DELIVERY_FAILED"
                : "PROVIDER_" + text(row.get("providerStatus")).toUpperCase(Locale.ROOT);
            WorkResult result = createIfAbsent(tenantId, maisonId, "NOTIFICATION", "notification-reconcile",
                ref, text(row.get("referenceNo")), type, "MEDIUM", row);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "NOTIFICATION");
        out.put("checked", rows.size());
        out.put("discrepancies", rows.size());
        out.put("created", created);
        out.put("existing", existing);
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "NOTIFICATION", "SUCCESS", "failed=" + rows.size() + ";created=" + created);
        return out;
    }

    private Map<String, Object> runSync(String tenantId, String maisonId) {
        Map<String, Object> raw = get(integrationUrl, "/api/v1/integrations/sync/status");
        List<Map<String, Object>> checkpoints = list(raw.get("checkpoints"));
        int created = 0, existing = 0, checked = 0;
        for (Map<String, Object> cp : checkpoints) {
            if (!Boolean.TRUE.equals(cp.get("stale")) && !"FAILED".equalsIgnoreCase(text(cp.get("status")))) continue;
            checked++;
            String syncKey = text(cp.get("syncKey"));
            String ref = firstNonBlank(syncKey, "sync");
            WorkResult result = createIfAbsent(tenantId, maisonId, "SYNC", "sync-reconcile",
                ref, null, "SYNC_FAILED_OR_STALE", "HIGH", cp);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> conflictRaw = get(integrationUrl, "/api/v1/integrations/sync/conflicts");
        List<Map<String, Object>> conflicts = list(conflictRaw.get("data"));
        for (Map<String, Object> conflict : conflicts) {
            String domain = text(conflict.get("domain"));
            String sourceId = firstNonBlank(text(conflict.get("sourceId")), "sync-conflict");
            String ref = firstNonBlank(sourceId, "sync-conflict");
            WorkResult result = createIfAbsent(tenantId, maisonId, "SYNC", "sync-conflict-reconcile",
                ref, null, "VERSION_CONFLICT", "MEDIUM", conflict);
            if (result.created()) created++; else existing++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("domain", "SYNC");
        out.put("checked", checked + conflicts.size());
        out.put("discrepancies", checked + conflicts.size());
        out.put("created", created);
        out.put("existing", existing);
        out.put("syncConflicts", conflicts.size());
        out.put("runAt", LocalDateTime.now());
        audit(tenantId, "RECONCILE_RUN", "SYNC", "SUCCESS",
            "staleOrFailed=" + checked + ";conflicts=" + conflicts.size() + ";created=" + created);
        return out;
    }

    private WorkResult createIfAbsent(String tenantId, String maisonId, String domain, String taskKey,
                                      String externalRef, String orderNo, String discrepancyType,
                                      String severity, Map<String, Object> payload) {
        String ref = externalRef == null ? domain + "-" + UUID.randomUUID().toString().substring(0, 8) : externalRef;
        var existing = repository.findFirstByTenantIdAndDomainAndExternalRefAndDiscrepancyTypeAndStatusIn(
            tenantId, domain, ref, discrepancyType, ACTIVE_STATUSES);
        if (existing.isPresent()) {
            ReconciliationWorkItem item = existing.get();
            item.setPayloadJson(writeJson(payload));
            repository.save(item);
            return new WorkResult(item, false);
        }
        ReconciliationWorkItem item = new ReconciliationWorkItem();
        item.setWorkItemNo("RECW-" + UUID.randomUUID().toString().replace("-", "").substring(0, 18).toUpperCase(Locale.ROOT));
        item.setTenantId(tenantId);
        item.setMaisonId(maisonId);
        item.setDomain(domain);
        item.setTaskKey(taskKey);
        item.setExternalRef(ref);
        item.setOrderNo(orderNo);
        item.setDiscrepancyType(discrepancyType);
        item.setSeverity(severity);
        item.setStatus("OPEN");
        item.setPayloadJson(writeJson(payload));
        item.setReason("Detected by " + taskKey + " (" + domain + ")");
        ReconciliationWorkItem saved = repository.save(item);
        return new WorkResult(saved, true);
    }

    @Transactional
    public Map<String, Object> createManual(Map<String, Object> body) {
        String tenantId = requireTenant();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "work item body is required");
        String domain = firstNonBlank(text(body.get("domain")), "MANUAL").toUpperCase(Locale.ROOT);
        String ref = firstNonBlank(text(body.get("externalRef")), text(body.get("orderNo")), "manual");
        String type = firstNonBlank(text(body.get("discrepancyType")), "MANUAL_DISCREPANCY");
        WorkResult result = createIfAbsent(tenantId, effectiveMaison(), domain, text(body.get("taskKey")),
            ref, text(body.get("orderNo")), type, firstNonBlank(text(body.get("severity")), "MEDIUM"), body);
        audit(tenantId, "RECONCILE_WORK_ITEM_CREATE", result.item().getWorkItemNo(), "SUCCESS",
            "domain=" + domain + ";type=" + type + ";created=" + result.created());
        Map<String, Object> out = view(result.item());
        out.put("created", result.created());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(int page, int size, String status, String domain) {
        String tenantId = requireTenant();
        String maisonId = effectiveMaison();
        List<ReconciliationWorkItem> all = repository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
            .filter(i -> maisonId == null || maisonId.isBlank() || i.getMaisonId() == null || maisonId.equals(i.getMaisonId()))
            .filter(i -> status == null || status.isBlank() || status.equalsIgnoreCase(i.getStatus()))
            .filter(i -> domain == null || domain.isBlank() || domain.equalsIgnoreCase(i.getDomain()))
            .toList();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int from = Math.min(safePage * safeSize, all.size());
        int to = Math.min(from + safeSize, all.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", all.subList(from, to).stream().map(this::view).toList());
        out.put("total", all.size());
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("hasNext", to < all.size());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        String tenantId = requireTenant();
        List<ReconciliationWorkItem> all = repository.findByTenantIdOrderByCreatedAtDesc(tenantId);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        Map<String, Long> byDomain = new LinkedHashMap<>();
        long open = 0;
        for (ReconciliationWorkItem item : all) {
            byStatus.merge(item.getStatus(), 1L, Long::sum);
            byDomain.merge(item.getDomain(), 1L, Long::sum);
            if (ACTIVE_STATUSES.contains(item.getStatus())) open++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", (long) all.size());
        out.put("open", open);
        out.put("byStatus", byStatus);
        out.put("byDomain", byDomain);
        out.put("tenantId", tenantId);
        return out;
    }

    @Transactional
    public Map<String, Object> retry(Long id) {
        ReconciliationWorkItem item = requireItem(id);
        requireWritableTenant();
        if (!ACTIVE_STATUSES.contains(item.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only active work item can be retried; current status " + item.getStatus());
        }
        item.setStatus("RETRYING");
        item.setLastAction("RETRY");
        item.setLastActionBy(actor());
        repository.save(item);
        Map<String, Object> rerun = null;
        try {
            rerun = run(item.getDomain().toLowerCase(Locale.ROOT), Map.of());
        } catch (RuntimeException e) {
            item.setStatus("OPEN");
            item.setReason(truncate("Retry failed: " + e.getMessage(), 500));
            item.setLastAction("RETRY_FAILED");
            item.setLastActionBy(actor());
            repository.save(item);
            audit(item.getTenantId(), "RECONCILE_WORK_ITEM_RETRY", item.getWorkItemNo(), "FAILURE", e.getMessage());
            throw e;
        }
        item.setStatus("OPEN");
        item.setLastAction("RETRY");
        item.setLastActionBy(actor());
        repository.save(item);
        audit(item.getTenantId(), "RECONCILE_WORK_ITEM_RETRY", item.getWorkItemNo(), "SUCCESS",
            "rerunCreated=" + rerun.get("created"));
        Map<String, Object> out = view(item);
        out.put("rerun", rerun);
        return out;
    }

    @Transactional
    public Map<String, Object> ignore(Long id, String reason) {
        ReconciliationWorkItem item = requireItem(id);
        requireWritableTenant();
        if (reason == null || reason.trim().length() < 3) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason is required (minimum 3 characters)");
        }
        if (!"OPEN".equals(item.getStatus()) && !"RETRYING".equals(item.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only OPEN/RETRYING work item can be ignored; current status " + item.getStatus());
        }
        item.setStatus("IGNORED");
        item.setReason(reason.trim());
        item.setLastAction("IGNORE");
        item.setLastActionBy(actor());
        item.setResolvedAt(LocalDateTime.now());
        repository.save(item);
        audit(item.getTenantId(), "RECONCILE_WORK_ITEM_IGNORE", item.getWorkItemNo(), "SUCCESS", reason.trim());
        return view(item);
    }

    @Transactional
    public Map<String, Object> close(Long id, String reason) {
        ReconciliationWorkItem item = requireItem(id);
        requireWritableTenant();
        if ("CLOSED".equals(item.getStatus())) return view(item);
        item.setStatus("CLOSED");
        if (reason != null && !reason.isBlank()) item.setReason(reason.trim());
        item.setLastAction("CLOSE");
        item.setLastActionBy(actor());
        item.setResolvedAt(LocalDateTime.now());
        repository.save(item);
        audit(item.getTenantId(), "RECONCILE_WORK_ITEM_CLOSE", item.getWorkItemNo(), "SUCCESS",
            reason == null ? "" : reason.trim());
        return view(item);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> exportCsv(String status, String domain) {
        Map<String, Object> listed = list(0, 5000, status, domain);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) listed.get("data");
        StringBuilder csv = new StringBuilder("workItemNo,domain,externalRef,orderNo,discrepancyType,severity,status,assignee,reason,createdAt,resolvedAt\n");
        for (Map<String, Object> row : rows) {
            csv.append(cell(row.get("workItemNo"))).append(',')
                .append(cell(row.get("domain"))).append(',')
                .append(cell(row.get("externalRef"))).append(',')
                .append(cell(row.get("orderNo"))).append(',')
                .append(cell(row.get("discrepancyType"))).append(',')
                .append(cell(row.get("severity"))).append(',')
                .append(cell(row.get("status"))).append(',')
                .append(cell(row.get("assignee"))).append(',')
                .append(cell(row.get("reason"))).append(',')
                .append(cell(row.get("createdAt"))).append(',')
                .append(cell(row.get("resolvedAt"))).append('\n');
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("filename", "reconciliation-work-items.csv");
        out.put("contentType", "text/csv");
        out.put("total", rows.size());
        out.put("csv", csv.toString());
        out.put("watermark", "CE-RECON-EXPORT-" + actor() + "-" + System.currentTimeMillis());
        audit(requireTenant(), "RECONCILE_EXPORT", status == null ? "ALL" : status, "SUCCESS", "rows=" + rows.size());
        return out;
    }

    private Map<String, Object> view(ReconciliationWorkItem item) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", item.getId());
        v.put("workItemNo", item.getWorkItemNo());
        v.put("tenantId", item.getTenantId());
        v.put("maisonId", item.getMaisonId());
        v.put("domain", item.getDomain());
        v.put("taskKey", item.getTaskKey());
        v.put("externalRef", item.getExternalRef());
        v.put("orderNo", item.getOrderNo());
        v.put("discrepancyType", item.getDiscrepancyType());
        v.put("severity", item.getSeverity());
        v.put("status", item.getStatus());
        v.put("assignee", item.getAssignee());
        v.put("reason", item.getReason());
        v.put("payload", readJson(item.getPayloadJson()));
        v.put("lastAction", item.getLastAction());
        v.put("lastActionBy", item.getLastActionBy());
        v.put("createdAt", item.getCreatedAt());
        v.put("updatedAt", item.getUpdatedAt());
        v.put("resolvedAt", item.getResolvedAt());
        return v;
    }

    private ReconciliationWorkItem requireItem(Long id) {
        ReconciliationWorkItem item = repository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Work item not found: " + id));
        if (!requireTenant().equals(item.getTenantId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Work item not found: " + id);
        }
        return item;
    }

    private void requireWritableTenant() {
        UserContext ctx = UserContext.get();
        if (ctx != null && ctx.isGroupWorkspace()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace is read-only for reconciliation work items");
        }
    }

    private String requireTenant() {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getTenantId() == null || ctx.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        return ctx.getTenantId();
    }

    private String effectiveMaison() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return null;
        return ctx.getMaisonId() != null && !ctx.getMaisonId().isBlank()
            ? ctx.getMaisonId() : ctx.getTenantId();
    }

    private void audit(String tenantId, String action, String objectId, String result, String detail) {
        try {
            auditService.recordAction("RECONCILIATION", objectId, action, actor(), result, null,
                "tenant=" + tenantId + ";" + (detail == null ? "" : detail));
        } catch (Exception ignored) { /* reconciliation state remains authoritative */ }
    }

    private Map<String, Object> get(String baseUrl, String path) {
        try {
            Map<?, ?> response = webClientBuilder.baseUrl(baseUrl).build().get().uri(path)
                .retrieve().bodyToMono(Map.class)
                .block(Duration.ofMillis(Math.max(timeoutMs, 200)));
            return dataMap(response);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Reconciliation source unavailable (" + path + "): " + e.getClass().getSimpleName());
        }
    }

    private Map<String, Object> post(String baseUrl, String path, Object body) {
        try {
            Map<?, ?> response = webClientBuilder.baseUrl(baseUrl).build().post().uri(path)
                .bodyValue(body == null ? Map.of() : body)
                .retrieve().bodyToMono(Map.class)
                .block(Duration.ofMillis(Math.max(timeoutMs, 200)));
            return dataMap(response);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Reconciliation source unavailable (" + path + "): " + e.getClass().getSimpleName());
        }
    }

    private Map<String, Object> dataMap(Map<?, ?> response) {
        if (response == null) return new LinkedHashMap<>();
        Object data = response.get("data");
        Object source = data instanceof Map<?, ?> ? data : response;
        Map<String, Object> out = new LinkedHashMap<>();
        if (source instanceof Map<?, ?> map) {
            map.forEach((k, v) -> out.put(String.valueOf(k), v));
        }
        return out;
    }

    private static List<Map<String, Object>> list(Object raw) {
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

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception e) { return null; }
    }

    private Object readJson(String json) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return null; }
    }

    private static String cell(Object value) {
        if (value == null) return "";
        String s = String.valueOf(value);
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return "system";
        return ctx.getUsername() != null && !ctx.getUsername().isBlank() ? ctx.getUsername()
            : ctx.getUserId() == null ? "system" : ctx.getUserId();
    }

    private record WorkResult(ReconciliationWorkItem item, boolean created) {}
}
