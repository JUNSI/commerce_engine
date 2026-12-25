package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * B-06 manual risk review SLA view: computes elapsed time and SLA breach against the
 * configured review SLA for real PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE orders.
 */
@RestController
@RequestMapping("/admin/api/v1/orders/risk-review")
@RequiredArgsConstructor
public class RiskReviewSlaController {

    private final OrderServiceClient orderServiceClient;
    private final AuditService auditService;

    @Value("${ce.admin.risk-review.sla-hours:24}")
    private long slaHours;

    @RequirePermission("oc:order:view")
    @GetMapping("/sla")
    public Result<Map<String, Object>> sla() {
        List<Map<String, Object>> items = new ArrayList<>();
        int breached = 0;
        LocalDateTime now = LocalDateTime.now();
        for (String status : List.of("PENDING_REVIEW", "RISK_REVIEW", "RISK_UNAVAILABLE")) {
            Map<String, Object> response = orderServiceClient.listOrders(0, 200, status);
            if (response == null || !(response.get("data") instanceof Map<?, ?> data)) continue;
            Object content = data.get("content");
            if (!(content instanceof List<?> rows)) continue;
            for (Object raw : rows) {
                if (!(raw instanceof Map<?, ?> row)) continue;
                Map<String, Object> item = new LinkedHashMap<>();
                String orderNo = text(row.get("orderNo"));
                String orderStatus = text(row.get("status"));
                if (orderStatus == null || !orderStatus.equalsIgnoreCase(status)) continue;
                LocalDateTime createdAt = parseDate(row.get("createdAt"));
                LocalDateTime deadline = createdAt == null ? null : createdAt.plusHours(Math.max(slaHours, 1));
                boolean isBreached = deadline != null && deadline.isBefore(now);
                if (isBreached) breached++;
                item.put("id", row.get("id"));
                item.put("orderNo", orderNo);
                item.put("status", orderStatus);
                item.put("riskDecision", row.get("riskDecision"));
                item.put("createdAt", row.get("createdAt"));
                item.put("slaDeadline", deadline);
                item.put("slaHours", slaHours);
                item.put("elapsedMinutes", createdAt == null ? null : Duration.between(createdAt, now).toMinutes());
                item.put("slaBreached", isBreached);
                item.put("reviewer", row.get("riskReviewer"));
                item.put("reviewedAt", row.get("riskReviewAt"));
                item.put("availableActions", List.of("approve", "reject"));
                items.add(item);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("slaHours", slaHours);
        out.put("total", items.size());
        out.put("breached", breached);
        out.put("items", items);
        out.put("checkedAt", now);
        if (breached > 0) {
            try {
                String actor = UserContext.get() == null ? "system"
                    : (UserContext.get().getUsername() == null ? UserContext.get().getUserId() : UserContext.get().getUsername());
                auditService.recordAction("RISK_REVIEW_SLA", "risk-review", "SLA_BREACH_ALERT", actor, "ALERTED",
                    null, "breached=" + breached + ";slaHours=" + slaHours);
            } catch (Exception ignored) { /* SLA response remains authoritative */ }
        }
        return Result.ok(out, TraceContext.getOrCreate());
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static LocalDateTime parseDate(Object raw) {
        if (raw == null) return null;
        String value = String.valueOf(raw).trim();
        if (value.isEmpty()) return null;
        try { return LocalDateTime.parse(value); } catch (Exception ignored) { /* try offset */ }
        try { return java.time.OffsetDateTime.parse(value).toLocalDateTime(); } catch (Exception ignored) { /* try iso */ }
        try { return java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime(); } catch (Exception ignored) { }
        return null;
    }
}
