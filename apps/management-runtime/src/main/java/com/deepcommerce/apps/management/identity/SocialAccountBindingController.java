package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/identity/social-login/bindings")
@RequiredArgsConstructor
public class SocialAccountBindingController {

    private final SocialAccountBindingService service;

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam String customerId) {
        return Result.ok(service.list(customerId), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping("/profile")
    public Result<Map<String, Object>> profile(@RequestParam String customerId) {
        return Result.ok(service.profile(customerId), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/bind")
    public Result<Map<String, Object>> bind(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.bind(text(body, "customerId"), text(body, "provider"),
            text(body, "providerSubject"), text(body, "openid"), text(body, "unionid"),
            text(body, "email"), text(body, "displayName"),
            body != null && body.get("profileConsent") instanceof Boolean b ? b : null),
            TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/unbind")
    public Result<Map<String, Object>> unbind(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.unbind(text(body, "customerId"), text(body, "provider"),
            text(body, "providerSubject")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/consent")
    public Result<Map<String, Object>> consent(@RequestBody(required = false) Map<String, Object> body) {
        boolean consent = body != null && body.get("profileConsent") instanceof Boolean b && b;
        return Result.ok(service.updateConsent(text(body, "customerId"), text(body, "provider"), consent),
            TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
