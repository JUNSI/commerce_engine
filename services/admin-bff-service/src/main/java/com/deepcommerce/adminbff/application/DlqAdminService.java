package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.reconciliation.DeadLetterOperation;
import com.deepcommerce.adminbff.domain.reconciliation.DeadLetterOperationRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A-06 DLQ operations: query unresolved/resolved dead letters, replay (dispatches payload
 * to configured replay endpoint, fail-closed when unavailable), skip and manual-handle
 * with operator, reason and audit trail.
 */
@Service
@RequiredArgsConstructor
public class DlqAdminService {

    private final DeadLetterRepository deadLetterRepository;
    private final DeadLetterOperationRepository operationRepository;
    private final AuditService auditService;
    private final HighRiskApprovalService highRiskApprovalService;
    private final ObjectMapper objectMapper;

    @Value("${ce.admin.dlq.replay-url:${CE_ADMIN_DLQ_REPLAY_URL:}}")
    private String replayUrl;

    @Value("${ce.admin.dlq.replay-timeout-ms:2000}")
    private long replayTimeoutMs;

    @Transactional(readOnly = true)
    public Map<String, Object> list(int page, int size, String status) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<DeadLetterEvent> result = deadLetterRepository.findAll(
            PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt")));
        List<Map<String, Object>> rows = new ArrayList<>();
        String filter = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        Map<Long, DeadLetterOperation> latestOps = latestOps(result.getContent());
        for (DeadLetterEvent event : result.getContent()) {
            Map<String, Object> view = view(event, latestOps.get(event.getId()));
            if (filter != null && !filter.equals(view.get("status"))) continue;
            rows.add(view);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", rows);
        out.put("total", result.getTotalElements());
        out.put("page", safePage);
        out.put("size", safeSize);
        out.put("unresolved", deadLetterRepository.countByResolvedAtIsNull());
        out.put("hasNext", result.hasNext());
        return out;
    }

    @Transactional
    public Map<String, Object> replay(Long id) {
        DeadLetterEvent event = requireEvent(id);
        if (event.getResolvedAt() != null) {
            throw new DcException(DcErrorCode.CONFLICT, "Dead letter event is already resolved: " + id);
        }
        highRiskApprovalService.requireApproved("DLQ_REPLAY", "DLQ", String.valueOf(id), null);
        if (replayUrl == null || replayUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "DLQ replay endpoint is not configured (ce.admin.dlq.replay-url); refusing to fake replay");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", event.getEventId());
        payload.put("eventType", event.getEventType());
        payload.put("payload", event.getPayload());
        payload.put("retryCount", event.getRetryCount());
        payload.put("replayRequestedBy", actor());
        payload.put("replayRequestedAt", LocalDateTime.now().toString());
        try {
            String json = objectMapper.writeValueAsString(payload);
            InternalHttpClient.Response response = InternalHttpClient.postJson(replayUrl, json,
                Map.of("Content-Type", "application/json", "Accept", "application/json"),
                Duration.ofMillis(Math.max(replayTimeoutMs, 100)));
            if (response.status() < 200 || response.status() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "DLQ replay endpoint returned HTTP " + response.status());
            }
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "DLQ replay dispatch failed: " + e.getClass().getSimpleName());
        }
        event.setRetryCount((event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1);
        event.setResolvedAt(null);
        deadLetterRepository.save(event);
        DeadLetterOperation op = recordOperation(event.getId(), "REPLAY",
            "dispatched to replay endpoint; retryCount=" + event.getRetryCount());
        audit(event, "REPLAY", "SUCCESS", "retryCount=" + event.getRetryCount());
        Map<String, Object> view = view(event, op);
        view.put("replayed", true);
        return view;
    }

    @Transactional
    public Map<String, Object> skip(Long id, String reason) {
        String note = requireReason(reason);
        DeadLetterEvent event = requireEvent(id);
        event.setResolvedAt(java.time.Instant.now());
        deadLetterRepository.save(event);
        DeadLetterOperation op = recordOperation(id, "SKIPPED", note);
        audit(event, "SKIP", "SUCCESS", note);
        return view(event, op);
    }

    @Transactional
    public Map<String, Object> markManual(Long id, String reason) {
        String note = requireReason(reason);
        DeadLetterEvent event = requireEvent(id);
        event.setResolvedAt(java.time.Instant.now());
        deadLetterRepository.save(event);
        DeadLetterOperation op = recordOperation(id, "MANUAL", note);
        audit(event, "MANUAL", "SUCCESS", note);
        return view(event, op);
    }

    @Transactional
    public Map<String, Object> ingest(Map<String, Object> body) {
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "dead letter body is required");
        String eventId = requireText(body.get("eventId"), "eventId");
        String eventType = requireText(body.get("eventType"), "eventType");
        DeadLetterEvent event = new DeadLetterEvent();
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setPayload(body.get("payload") == null ? null : String.valueOf(body.get("payload")));
        event.setErrorMessage(body.get("errorMessage") == null ? null : String.valueOf(body.get("errorMessage")));
        event.setStackTrace(body.get("stackTrace") == null ? null : String.valueOf(body.get("stackTrace")));
        event.setRetryCount(body.get("retryCount") instanceof Number n ? n.intValue() : 0);
        event = deadLetterRepository.save(event);
        return view(event, null);
    }

    private DeadLetterOperation recordOperation(Long eventId, String action, String note) {
        DeadLetterOperation op = new DeadLetterOperation();
        op.setEventId(eventId);
        op.setAction(action);
        op.setOperator(actor());
        op.setNote(note == null ? null : note.length() > 500 ? note.substring(0, 500) : note);
        return operationRepository.save(op);
    }

    private Map<Long, DeadLetterOperation> latestOps(List<DeadLetterEvent> events) {
        if (events.isEmpty()) return Map.of();
        List<Long> ids = events.stream().map(DeadLetterEvent::getId).toList();
        Map<Long, DeadLetterOperation> latest = new LinkedHashMap<>();
        for (DeadLetterOperation op : operationRepository.findByEventIdInOrderByCreatedAtDescIdDesc(ids)) {
            latest.putIfAbsent(op.getEventId(), op);
        }
        return latest;
    }

    private Map<String, Object> view(DeadLetterEvent event, DeadLetterOperation latestOp) {
        String status;
        if (event.getResolvedAt() != null) {
            status = latestOp == null ? "RESOLVED"
                : ("MANUAL".equals(latestOp.getAction()) ? "MANUAL" : "SKIPPED");
        } else {
            status = latestOp != null && "REPLAY".equals(latestOp.getAction()) ? "REPLAYED" : "OPEN";
        }
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", event.getId());
        v.put("eventId", event.getEventId());
        v.put("eventType", event.getEventType());
        v.put("payload", event.getPayload());
        v.put("errorMessage", event.getErrorMessage());
        v.put("retryCount", event.getRetryCount());
        v.put("status", status);
        v.put("createdAt", event.getCreatedAt());
        v.put("resolvedAt", event.getResolvedAt());
        v.put("lastAction", latestOp == null ? null : latestOp.getAction());
        v.put("lastActionBy", latestOp == null ? null : latestOp.getOperator());
        v.put("lastActionNote", latestOp == null ? null : latestOp.getNote());
        v.put("lastActionAt", latestOp == null ? null : latestOp.getCreatedAt());
        v.put("traceable", true);
        return v;
    }

    private DeadLetterEvent requireEvent(Long id) {
        if (id == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "id is required");
        return deadLetterRepository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Dead letter event not found: " + id));
    }

    private void audit(DeadLetterEvent event, String action, String result, String detail) {
        try {
            auditService.recordAction("DLQ_EVENT", String.valueOf(event.getId()), action, actor(), result,
                null, "eventId=" + event.getEventId() + ";eventType=" + event.getEventType() + ";detail=" + detail);
        } catch (Exception ignored) { /* DLQ result remains authoritative */ }
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.trim().length() < 3) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason is required (minimum 3 characters)");
        }
        return reason.trim();
    }

    private static String requireText(Object raw, String field) {
        String value = raw == null ? null : String.valueOf(raw).trim();
        if (value == null || value.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        }
        return value;
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return "system";
        return ctx.getUsername() != null && !ctx.getUsername().isBlank() ? ctx.getUsername()
            : ctx.getUserId() == null ? "system" : ctx.getUserId();
    }
}
