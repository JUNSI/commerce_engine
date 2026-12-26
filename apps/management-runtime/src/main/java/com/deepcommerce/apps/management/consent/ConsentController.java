package com.deepcommerce.apps.management.consent;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/consent")
@RequiredArgsConstructor
public class ConsentController {

    private final ConsentLedgerService consentLedgerService;

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping("/records")
    public Result<List<Map<String, Object>>> list(
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String recipient,
            @RequestParam(required = false) String purpose) {
        return Result.ok(consentLedgerService.list(subject, channel, recipient, purpose), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/records")
    public Result<Map<String, Object>> upsert(@RequestBody(required = false) Map<String, Object> body) {
        String subject = text(body, "subject", "customerId");
        String channel = text(body, "channel", null);
        String recipient = text(body, "recipient", "email");
        String purpose = text(body, "purpose", null);
        String status = text(body, "status", "action");
        String policyVersion = text(body, "policyVersion", null);
        String evidence = text(body, "evidence", "reason");
        return Result.ok(consentLedgerService.upsert(subject, channel, recipient, purpose, status, policyVersion, evidence),
            TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/withdraw")
    public Result<Map<String, Object>> withdraw(@RequestBody(required = false) Map<String, Object> body) {
        String subject = text(body, "subject", "customerId");
        String channel = text(body, "channel", null);
        String recipient = text(body, "recipient", "email");
        String purpose = text(body, "purpose", null);
        String policyVersion = text(body, "policyVersion", null);
        String evidence = text(body, "evidence", "reason");
        return Result.ok(consentLedgerService.upsert(subject, channel, recipient, purpose, "WITHDRAWN", policyVersion, evidence),
            TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping("/propagation")
    public Result<List<Map<String, Object>>> propagation(@RequestParam(required = false) String subject) {
        return Result.ok(consentLedgerService.propagation(subject), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view|dc:dashboard:view")
    @GetMapping("/check")
    public Result<Map<String, Object>> check(@RequestParam String channel,
                                             @RequestParam String recipient,
                                             @RequestParam(required = false) String purpose) {
        return Result.ok(consentLedgerService.check(channel, recipient, purpose), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String primary, String fallback) {
        if (body == null) return null;
        Object value = body.get(primary);
        if (value == null && fallback != null) value = body.get(fallback);
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
