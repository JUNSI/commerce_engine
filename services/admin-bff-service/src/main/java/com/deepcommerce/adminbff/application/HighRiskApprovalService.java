package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.approval.HighRiskApproval;
import com.deepcommerce.adminbff.domain.approval.HighRiskApprovalRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central high-risk approval governance: action thresholds, maker-checker, expiry and
 * optional time-bound break-glass. Approval facts are persisted and audited; domain
 * services may query {@link #isApproved} or require an approval reference.
 */
@Service
@RequiredArgsConstructor
public class HighRiskApprovalService {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_EXPIRED = "EXPIRED";
    public static final String STATUS_NOT_REQUIRED = "NOT_REQUIRED";

    private static final Set<String> ALERTED_ANOMALIES = ConcurrentHashMap.newKeySet();

    private static final List<String> KNOWN_ACTIONS = List.of(
        "REFUND", "POLICY_ACTIVATE", "POLICY_ROLLBACK", "ADAPTER_CONFIG", "ADAPTER_SWITCH",
        "INVENTORY_ADJUST", "INVOICE_RED_FLUSH", "AUDIT_EXPORT", "DLQ_REPLAY", "MANUAL_RISK_RELEASE");

    private final HighRiskApprovalRepository repository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Value("${ce.admin.high-risk-approval.rules:REFUND:1000,POLICY_ACTIVATE:0,POLICY_ROLLBACK:0,ADAPTER_CONFIG:0,ADAPTER_SWITCH:0,INVENTORY_ADJUST:0,INVOICE_RED_FLUSH:0,AUDIT_EXPORT:0,DLQ_REPLAY:0,MANUAL_RISK_RELEASE:0}")
    private String rules;

    @Value("${ce.admin.high-risk-approval.expiry-hours:24}")
    private long expiryHours;

    @Value("${ce.admin.high-risk-approval.break-glass-enabled:false}")
    private boolean breakGlassEnabled;

    @Value("${ce.admin.high-risk-approval.break-glass-minutes:15}")
    private long breakGlassMinutes;

    @Value("${ce.admin.high-risk-approval.enforcement-enabled:${CE_HIGH_RISK_APPROVAL_ENFORCEMENT_ENABLED:false}}")
    private boolean enforcementEnabled;

    @Transactional
    public Map<String, Object> request(String actionType, String targetType, String targetId,
                                       BigDecimal amount, String currency, String reason,
                                       Map<String, Object> metadata) {
        return request(actionType, targetType, targetId, amount, currency, reason, metadata, null);
    }

    @Transactional
    public Map<String, Object> request(String actionType, String targetType, String targetId,
                                       BigDecimal amount, String currency, String reason,
                                       Map<String, Object> metadata, Integer expiresInSeconds) {
        String action = normalizeAction(actionType);
        String tType = requireText(targetType, "targetType");
        String tId = requireText(targetId, "targetId");
        String actor = actor();
        BigDecimal threshold = thresholdFor(action);
        if (amount != null && threshold.signum() > 0 && amount.compareTo(threshold) < 0) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("required", false);
            out.put("status", STATUS_NOT_REQUIRED);
            out.put("actionType", action);
            out.put("thresholdAmount", threshold);
            out.put("amount", amount);
            out.put("message", "Amount is below approval threshold; step-up audit applies without maker-checker");
            return out;
        }
        HighRiskApproval entity = new HighRiskApproval();
        entity.setRequestNo("HRA-" + UUID.randomUUID().toString().replace("-", "").substring(0, 18).toUpperCase(Locale.ROOT));
        entity.setActionType(action);
        entity.setTargetType(tType);
        entity.setTargetId(tId);
        entity.setAmount(amount);
        entity.setCurrency(currency == null ? null : currency.trim().toUpperCase(Locale.ROOT));
        entity.setReason(trimToNull(reason));
        entity.setThresholdAmount(threshold);
        entity.setRequester(actor);
        entity.setStatus(STATUS_PENDING);
        entity.setBreakGlass(false);
        entity.setMetadataJson(writeJson(metadata));
        entity.setExpiresAt(expiresInSeconds != null
            ? LocalDateTime.now().plusSeconds(Math.max(expiresInSeconds, 1))
            : LocalDateTime.now().plusHours(Math.max(expiryHours, 1)));
        HighRiskApproval saved = repository.save(entity);
        audit(saved, "REQUEST", actor, "SUCCESS", "threshold=" + threshold + ";amount=" + amount);
        Map<String, Object> view = view(saved);
        view.put("required", true);
        return view;
    }

    @Transactional
    public Map<String, Object> approve(Long id, String comment) {
        HighRiskApproval entity = require(id);
        String actor = actor();
        if (entity.getRequester() != null && entity.getRequester().equalsIgnoreCase(actor)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Separation of duties: requester cannot approve their own high-risk request");
        }
        if (!STATUS_PENDING.equals(entity.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only PENDING approval can be approved; current status " + entity.getStatus());
        }
        if (entity.getExpiresAt() != null && entity.getExpiresAt().isBefore(LocalDateTime.now())) {
            entity.setStatus(STATUS_EXPIRED);
            repository.save(entity);
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Approval request has expired");
        }
        entity.setStatus(STATUS_APPROVED);
        entity.setApprover(actor);
        entity.setDecidedAt(LocalDateTime.now());
        if (trimToNull(comment) != null) {
            entity.setReason((entity.getReason() == null ? "" : entity.getReason() + "; ") + comment.trim());
        }
        HighRiskApproval saved = repository.save(entity);
        audit(saved, "APPROVE", actor, "SUCCESS", trimToNull(comment));
        return view(saved);
    }

    @Transactional
    public Map<String, Object> reject(Long id, String comment) {
        HighRiskApproval entity = require(id);
        String actor = actor();
        if (entity.getRequester() != null && entity.getRequester().equalsIgnoreCase(actor)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Separation of duties: requester cannot reject their own high-risk request");
        }
        if (!STATUS_PENDING.equals(entity.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only PENDING approval can be rejected; current status " + entity.getStatus());
        }
        entity.setStatus(STATUS_REJECTED);
        entity.setApprover(actor);
        entity.setDecidedAt(LocalDateTime.now());
        if (trimToNull(comment) != null) {
            entity.setReason((entity.getReason() == null ? "" : entity.getReason() + "; ") + comment.trim());
        }
        HighRiskApproval saved = repository.save(entity);
        audit(saved, "REJECT", actor, "SUCCESS", trimToNull(comment));
        return view(saved);
    }

    @Transactional
    public Map<String, Object> breakGlass(String actionType, String targetType, String targetId,
                                          String reason) {
        if (!breakGlassEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Break-glass is disabled (ce.admin.high-risk-approval.break-glass-enabled=false)");
        }
        String action = normalizeAction(actionType);
        String actor = actor();
        String effectiveReason = requireText(reason, "reason");
        if (effectiveReason.length() < 8) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Break-glass reason must be at least 8 characters");
        }
        HighRiskApproval entity = new HighRiskApproval();
        entity.setRequestNo("HRBG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 17).toUpperCase(Locale.ROOT));
        entity.setActionType(action);
        entity.setTargetType(requireText(targetType, "targetType"));
        entity.setTargetId(requireText(targetId, "targetId"));
        entity.setReason(effectiveReason);
        entity.setRequester(actor);
        entity.setApprover(actor);
        entity.setStatus(STATUS_APPROVED);
        entity.setBreakGlass(true);
        entity.setDecidedAt(LocalDateTime.now());
        entity.setExpiresAt(LocalDateTime.now().plusMinutes(Math.max(breakGlassMinutes, 1)));
        HighRiskApproval saved = repository.save(entity);
        audit(saved, "BREAK_GLASS", actor, "SUCCESS", "expiresAt=" + saved.getExpiresAt());
        return view(saved);
    }

    @Transactional(readOnly = true)
    public boolean isApproved(String actionType, String targetType, String targetId) {
        return repository.findFirstByActionTypeAndTargetTypeAndTargetIdOrderByCreatedAtDesc(
                normalizeAction(actionType), targetType, targetId)
            .map(a -> STATUS_APPROVED.equals(a.getStatus())
                && (a.getExpiresAt() == null || a.getExpiresAt().isAfter(LocalDateTime.now())))
            .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(int page, int size, String status) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Pageable pageable = PageRequest.of(safePage, safeSize);
        Page<HighRiskApproval> result = status == null || status.isBlank()
            ? repository.findAllByOrderByCreatedAtDesc(pageable)
            : repository.findByStatusOrderByCreatedAtDesc(status.trim().toUpperCase(Locale.ROOT), pageable);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", result.getContent().stream().map(this::view).toList());
        out.put("total", result.getTotalElements());
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("hasNext", result.hasNext());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(Long id) {
        return view(require(id));
    }

    @Transactional
    public int expireDue() {
        LocalDateTime now = LocalDateTime.now();
        int expired = 0;
        for (HighRiskApproval row : repository.findAll()) {
            boolean pendingExpired = STATUS_PENDING.equals(row.getStatus())
                && row.getExpiresAt() != null && row.getExpiresAt().isBefore(now);
            boolean breakGlassExpired = STATUS_APPROVED.equals(row.getStatus())
                && Boolean.TRUE.equals(row.getBreakGlass())
                && row.getExpiresAt() != null && row.getExpiresAt().isBefore(now);
            if (pendingExpired || breakGlassExpired) {
                row.setStatus(STATUS_EXPIRED);
                repository.save(row);
                audit(row, breakGlassExpired ? "BREAK_GLASS_EXPIRED" : "EXPIRED",
                    row.getRequester(), "SUCCESS", "expiredAt=" + row.getExpiresAt());
                expired++;
            }
        }
        return expired;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> check(String actionType, String targetType, String targetId) {
        String action = normalizeAction(actionType);
        requireText(targetType, "targetType");
        requireText(targetId, "targetId");
        HighRiskApproval latest = repository
            .findFirstByActionTypeAndTargetTypeAndTargetIdOrderByCreatedAtDesc(action, targetType, targetId)
            .orElse(null);
        boolean approved = latest != null && STATUS_APPROVED.equals(latest.getStatus())
            && (latest.getExpiresAt() == null || latest.getExpiresAt().isAfter(LocalDateTime.now()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("actionType", action);
        out.put("targetType", targetType);
        out.put("targetId", targetId);
        out.put("approved", approved);
        out.put("status", latest == null ? "NOT_FOUND" : latest.getStatus());
        out.put("requestNo", latest == null ? null : latest.getRequestNo());
        out.put("approver", latest == null ? null : latest.getApprover());
        out.put("expiresAt", latest == null ? null : latest.getExpiresAt());
        out.put("enforcementEnabled", enforcementEnabled);
        return out;
    }

    @Transactional(readOnly = true)
    public void requireApproved(String actionType, String targetType, String targetId, BigDecimal amount) {
        if (!enforcementEnabled) return;
        Map<String, Object> check = check(actionType, targetType, targetId);
        if (!Boolean.TRUE.equals(check.get("approved"))) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "APPROVAL_REQUIRED: independent approval required for " + actionType
                    + " on " + targetType + ":" + targetId);
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> anomalies() {
        LocalDateTime now = LocalDateTime.now();
        List<HighRiskApproval> all = repository.findAll();
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> burst = new LinkedHashMap<>();
        for (HighRiskApproval a : all) {
            String key = a.getRequester() + ":" + a.getActionType();
            burst.merge(key, 1L, Long::sum);
            if (Boolean.TRUE.equals(a.getBreakGlass())) {
                rows.add(anomaly(a, "BREAK_GLASS_USED",
                    "Break-glass authorization recorded for " + a.getActionType(),
                    "HIGH"));
            }
            if (STATUS_APPROVED.equals(a.getStatus()) && a.getExpiresAt() != null
                && a.getExpiresAt().isBefore(now) && Boolean.TRUE.equals(a.getBreakGlass())) {
                rows.add(anomaly(a, "BREAK_GLASS_EXPIRED", "Break-glass authorization expired", "MEDIUM"));
            }
            if (STATUS_PENDING.equals(a.getStatus()) && a.getExpiresAt() != null && a.getExpiresAt().isBefore(now)) {
                rows.add(anomaly(a, "APPROVAL_EXPIRED_PENDING",
                    "High-risk approval expired while still pending", "MEDIUM"));
            }
            if (a.getCreatedAt() != null) {
                int hour = a.getCreatedAt().getHour();
                if (hour < 9 || hour >= 21) {
                    rows.add(anomaly(a, "AFTER_HOURS_HIGH_RISK",
                        "High-risk operation requested outside business hours (" + hour + ":00)",
                        "MEDIUM"));
                }
            }
            if (a.getRequester() != null && a.getRequester().equalsIgnoreCase(a.getApprover())
                && !Boolean.TRUE.equals(a.getBreakGlass())) {
                rows.add(anomaly(a, "MAKER_CHECKER_VIOLATION",
                    "Requester and approver are the same actor", "HIGH"));
            }
        }
        for (Map.Entry<String, Long> entry : burst.entrySet()) {
            if (entry.getValue() >= 5) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("rule", "REPEATED_HIGH_RISK_BURST");
                row.put("severity", "HIGH");
                row.put("subject", entry.getKey().split(":")[0]);
                row.put("detail", "Actor requested " + entry.getValue() + " high-risk operations for "
                    + entry.getKey().split(":")[1]);
                row.put("detectedAt", now);
                rows.add(row);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", rows.size());
        out.put("anomalies", rows);
        out.put("enforcementEnabled", enforcementEnabled);
        out.put("scannedAt", now);
        return out;
    }

    private Map<String, Object> anomaly(HighRiskApproval a, String rule, String detail, String severity) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("rule", rule);
        row.put("severity", severity);
        row.put("requestNo", a.getRequestNo());
        row.put("actionType", a.getActionType());
        row.put("targetType", a.getTargetType());
        row.put("targetId", a.getTargetId());
        row.put("requester", a.getRequester());
        row.put("approver", a.getApprover());
        row.put("status", a.getStatus());
        row.put("detail", detail);
        row.put("detectedAt", LocalDateTime.now());
        return row;
    }

    /** Scheduled expiry includes time-bound break-glass authorizations and pending requests. */
    @Scheduled(fixedDelayString = "${ce.admin.high-risk-approval.expiry-scan-ms:30000}")
    public void scheduledExpire() {
        try { expireDue(); } catch (RuntimeException ignored) { /* next sweep retries */ }
    }

    /** Scheduled anomaly scan emits audit alerts for break-glass/burst/SoD anomalies. */
    @Scheduled(fixedDelayString = "${ce.admin.high-risk-approval.anomaly-scan-ms:60000}",
        initialDelayString = "${ce.admin.high-risk-approval.anomaly-scan-initial-delay-ms:30000}")
    public void scheduledAnomalyScan() {
        try {
            Map<String, Object> report = anomalies();
            Object raw = report.get("anomalies");
            if (!(raw instanceof List<?> list)) return;
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> row)) continue;
                String rule = String.valueOf(row.get("rule"));
                String severity = String.valueOf(row.get("severity"));
                if (!"HIGH".equalsIgnoreCase(severity)) continue;
                String fingerprint = rule + ":" + row.get("requestNo") + ":" + row.get("subject");
                if (!ALERTED_ANOMALIES.add(fingerprint)) continue;
                try {
                    auditService.recordAction("HIGH_RISK_ANOMALY", fingerprint, rule,
                        row.get("requester") == null ? "system" : String.valueOf(row.get("requester")),
                        "ALERTED", null, String.valueOf(row.get("detail")));
                } catch (Exception ignored) { /* scan continues */ }
            }
        } catch (RuntimeException ignored) { /* scan never breaks service */ }
    }

    private HighRiskApproval require(Long id) {
        if (id == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "id is required");
        return repository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "approval not found: " + id));
    }

    private BigDecimal thresholdFor(String action) {
        if (rules == null || rules.isBlank()) return BigDecimal.ZERO;
        for (String entry : rules.split(",")) {
            String item = entry.trim();
            int idx = item.lastIndexOf(':');
            if (idx <= 0) continue;
            if (item.substring(0, idx).trim().equalsIgnoreCase(action)) {
                try {
                    return new BigDecimal(item.substring(idx + 1).trim());
                } catch (NumberFormatException ignored) {
                    return BigDecimal.ZERO;
                }
            }
        }
        return BigDecimal.ZERO;
    }

    private Map<String, Object> view(HighRiskApproval a) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", a.getId());
        v.put("requestNo", a.getRequestNo());
        v.put("actionType", a.getActionType());
        v.put("targetType", a.getTargetType());
        v.put("targetId", a.getTargetId());
        v.put("amount", a.getAmount());
        v.put("currency", a.getCurrency());
        v.put("reason", a.getReason());
        v.put("thresholdAmount", a.getThresholdAmount());
        v.put("requester", a.getRequester());
        v.put("approver", a.getApprover());
        v.put("status", a.getStatus());
        v.put("breakGlass", a.getBreakGlass());
        v.put("requestedAt", a.getRequestedAt());
        v.put("decidedAt", a.getDecidedAt());
        v.put("expiresAt", a.getExpiresAt());
        v.put("metadata", readJson(a.getMetadataJson()));
        return v;
    }

    private void audit(HighRiskApproval a, String action, String actor, String outcome, String detail) {
        try {
            auditService.recordAction("HIGH_RISK_APPROVAL", a.getRequestNo(), action, actor, outcome, null,
                "action=" + a.getActionType() + ";target=" + a.getTargetType() + ":" + a.getTargetId() + ";" + (detail == null ? "" : detail));
        } catch (Exception ignored) {
            // audit failure must not hide the approval result; SIEM forwarder still records HTTP/audit trail
        }
    }

    private Map<String, Object> readJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return null;
        }
    }

    private static String normalizeAction(String raw) {
        String text = requireText(raw, "actionType").toUpperCase(Locale.ROOT);
        if (!KNOWN_ACTIONS.contains(text)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "actionType must be one of " + String.join(", ", KNOWN_ACTIONS));
        }
        return text;
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        return firstNonBlank(ctx.getUserId(), ctx.getUsername(), "unknown");
    }

    private static String requireText(String value, String field) {
        String t = trimToNull(value);
        if (t == null) throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        return t;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String s = value.trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
