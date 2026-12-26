package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.PrivacyLifecycleService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/privacy")
@RequiredArgsConstructor
public class PrivacyLifecycleController {

    private final PrivacyLifecycleService service;

    @RequirePermission("oc:customer:edit")
    @PostMapping("/subjects")
    public Result<Map<String, Object>> registerSubject(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.registerSubject(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view|sc:audit:view|oc:customer:view")
    @GetMapping("/status")
    public Result<Map<String, Object>> status(@RequestParam(required = false) String customerId) {
        return Result.ok(service.status(customerId), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @RequireStepUp
    @PostMapping("/subjects/{customerId}/legal-hold")
    public Result<Map<String, Object>> setLegalHold(@PathVariable String customerId,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.setLegalHold(customerId, text(body, "reason")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @RequireStepUp
    @PostMapping("/legal-holds/{id}/release")
    public Result<Map<String, Object>> releaseLegalHold(@PathVariable Long id,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.releaseLegalHold(id, text(body, "note")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @RequireStepUp
    @PostMapping("/subjects/{customerId}/erase")
    public Result<Map<String, Object>> erase(@PathVariable String customerId,
                                             @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.erase(customerId, text(body, "reason")), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
