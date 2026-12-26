package com.deepcommerce.detection.adapter.web;

import com.deepcommerce.detection.application.service.RiskCheckService;
import com.deepcommerce.detection.domain.entity.DetectionRule;
import com.deepcommerce.detection.domain.entity.DeviceFingerprint;
import com.deepcommerce.detection.domain.entity.RiskCheck;
import com.deepcommerce.detection.domain.entity.WhitelistEntry;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/detection")
@RequiredArgsConstructor
public class RiskCheckController {
    private final RiskCheckService service;

    @PostMapping("/evaluate")
    public Result<RiskCheck> evaluate(@RequestBody Map<String, Object> request) {
        if (!(request.get("amount") instanceof String amount) || !amount.matches("-?\\d+(\\.\\d{1,2})?")
                || !(request.get("currency") instanceof String currency) || !currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Expected a decimal amount string and three-letter currency code");
        }
        var input = new HashMap<>(request);
        input.put("amount", new BigDecimal(amount));
        RiskCheck check = service.evaluate(input);
        return Result.ok(check, TraceContext.getOrCreate());
    }

    @PostMapping("/rules")
    public Result<DetectionRule> createRule(@RequestBody CreateRuleRequest request) {
        DetectionRule rule = service.createRule(
                request.name(), request.condition(), request.action(),
                request.score(), request.priority(), request.active());
        return Result.ok(rule, TraceContext.getOrCreate());
    }

    @GetMapping("/rules")
    public Result<List<DetectionRule>> listRules(
            @RequestParam(name = "active", required = false) Boolean active) {
        List<DetectionRule> rules = service.listRules(active);
        return Result.ok(rules, TraceContext.getOrCreate());
    }

    @PutMapping("/rules/{id}")
    public Result<DetectionRule> updateRule(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        DetectionRule rule = service.updateRule(id, request);
        return Result.ok(rule, TraceContext.getOrCreate());
    }

    @DeleteMapping("/rules/{id}")
    public Result<Void> deleteRule(@PathVariable Long id) {
        service.deleteRule(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @PostMapping("/device-fingerprint")
    public Result<DeviceFingerprint> registerFingerprint(@RequestBody FingerprintRequest request) {
        DeviceFingerprint fp = service.registerFingerprint(
                request.fingerprint(), request.userAgent(), request.screenResolution());
        return Result.ok(fp, TraceContext.getOrCreate());
    }

    @PostMapping("/whitelists")
    public Result<WhitelistEntry> addWhitelist(@RequestBody WhitelistRequest request) {
        WhitelistEntry entry = service.addWhitelist(request.type(), request.value(), request.reason());
        return Result.ok(entry, TraceContext.getOrCreate());
    }

    public record CreateRuleRequest(String name, String condition, String action,
                                     Integer score, Integer priority, Boolean active) {}
    public record FingerprintRequest(String fingerprint, String userAgent, String screenResolution) {}
    public record WhitelistRequest(String type, String value, String reason) {}
}
