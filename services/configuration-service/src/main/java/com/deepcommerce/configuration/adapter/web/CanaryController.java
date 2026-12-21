package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.CanaryEvaluator;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@Profile("legacy-config")
@RequestMapping("/api/v1/canary")
@RequiredArgsConstructor
public class CanaryController {
    private final CanaryEvaluator evaluator;

    @GetMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(@RequestParam String flagKey,
                                                 @RequestParam(required = false) String userId) {
        boolean enabled = userId != null ? evaluator.isEnabled(flagKey, userId) : evaluator.isEnabled(flagKey);
        return Result.ok(Map.of("flagKey", flagKey, "userId", userId, "enabled", enabled), TraceContext.getOrCreate());
    }
}
