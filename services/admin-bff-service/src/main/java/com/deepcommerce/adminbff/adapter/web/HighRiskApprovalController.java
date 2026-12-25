package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.HighRiskApprovalService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/high-risk-approvals")
@RequiredArgsConstructor
public class HighRiskApprovalController {

    private final HighRiskApprovalService service;

    @RequirePermission("sc:approval:view|sc:approval:handle")
    @GetMapping
    public Result<Map<String, Object>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status) {
        return Result.ok(service.list(page, size, status), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:view|sc:approval:handle")
    @GetMapping("/{id}")
    public Result<Map<String, Object>> get(@PathVariable Long id) {
        return Result.ok(service.get(id), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle|oc:payment:refund|ic:adapter:operate|sc:config:edit")
    @PostMapping
    public Result<Map<String, Object>> request(@RequestBody(required = false) Map<String, Object> body) {
        String actionType = text(body, "actionType");
        String targetType = text(body, "targetType");
        String targetId = text(body, "targetId");
        BigDecimal amount = decimal(body == null ? null : body.get("amount"));
        String currency = text(body, "currency");
        String reason = text(body, "reason");
        Map<String, Object> metadata = body != null && body.get("metadata") instanceof Map<?, ?> map
            ? castMap(map) : null;
        Integer expiresInSeconds = body != null && body.get("expiresInSeconds") instanceof Number n
            ? n.intValue() : null;
        return Result.ok(service.request(actionType, targetType, targetId, amount, currency, reason, metadata,
            expiresInSeconds), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @RequireStepUp
    @PostMapping("/{id}/approve")
    public Result<Map<String, Object>> approve(@PathVariable Long id,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.approve(id, text(body, "comment")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @RequireStepUp
    @PostMapping("/{id}/reject")
    public Result<Map<String, Object>> reject(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.reject(id, text(body, "comment")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @RequireStepUp
    @PostMapping("/break-glass")
    public Result<Map<String, Object>> breakGlass(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.breakGlass(text(body, "actionType"), text(body, "targetType"),
            text(body, "targetId"), text(body, "reason")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:view|sc:approval:handle")
    @GetMapping("/anomalies")
    public Result<Map<String, Object>> anomalies() {
        return Result.ok(service.anomalies(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @PostMapping("/expire")
    public Result<Map<String, Object>> expire() {
        return Result.ok(Map.of("expired", service.expireDue()), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return new BigDecimal(n.toString());
        try {
            String s = String.valueOf(value).trim();
            return s.isEmpty() ? null : new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }
}
