package com.deepcommerce.compliance.adapter.web;

import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import com.deepcommerce.compliance.domain.entity.BlacklistEntry;
import com.deepcommerce.compliance.domain.entity.ComplianceCheck;
import com.deepcommerce.compliance.domain.entity.ComplianceRule;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/compliance")
@RequiredArgsConstructor
public class ComplianceCheckController {
    private final ComplianceCheckService service;

    @PostMapping("/check")
    public Result<ComplianceCheck> check(@RequestBody Map<String, Object> request) {
        ComplianceCheck check = service.check(request);
        return Result.ok(check, TraceContext.getOrCreate());
    }

    @PostMapping("/rules")
    public Result<ComplianceRule> createRule(@RequestBody CreateRuleRequest request) {
        ComplianceRule rule = service.createRule(
                request.ruleCode(), request.ruleType(), request.expression(),
                request.severity(), request.active());
        return Result.ok(rule, TraceContext.getOrCreate());
    }

    @GetMapping("/rules")
    public Result<List<ComplianceRule>> listRules(
            @RequestParam(name = "ruleType", required = false) String ruleType,
            @RequestParam(name = "active", required = false) Boolean active) {
        List<ComplianceRule> rules = service.listRules(ruleType, active);
        return Result.ok(rules, TraceContext.getOrCreate());
    }

    @PutMapping("/rules/{id}")
    public Result<ComplianceRule> updateRule(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        ComplianceRule rule = service.updateRule(id, request);
        return Result.ok(rule, TraceContext.getOrCreate());
    }

    @DeleteMapping("/rules/{id}")
    public Result<Void> deleteRule(@PathVariable Long id) {
        service.deleteRule(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @PostMapping("/blacklist")
    public Result<BlacklistEntry> addBlacklist(@RequestBody BlacklistRequest request) {
        BlacklistEntry entry = service.addBlacklist(
                request.type(), request.value(), request.reason(), request.expiryAt());
        return Result.ok(entry, TraceContext.getOrCreate());
    }

    @GetMapping("/blacklist")
    public Result<List<BlacklistEntry>> listBlacklist(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "value", required = false) String value) {
        List<BlacklistEntry> entries = service.listBlacklist(type, value);
        return Result.ok(entries, TraceContext.getOrCreate());
    }

    public record CreateRuleRequest(String ruleCode, String ruleType, String expression,
                                     String severity, Boolean active) {}
    public record BlacklistRequest(String type, String value, String reason, LocalDateTime expiryAt) {}
}
