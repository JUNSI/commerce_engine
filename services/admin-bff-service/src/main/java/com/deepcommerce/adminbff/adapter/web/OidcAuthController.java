package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.OidcAuthService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/auth/oidc")
@RequiredArgsConstructor
public class OidcAuthController {

    private final OidcAuthService service;

    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(service.status(), TraceContext.getOrCreate());
    }

    @PostMapping("/authorize")
    public Result<Map<String, Object>> authorize() {
        return Result.ok(service.authorize(), TraceContext.getOrCreate());
    }

    @PostMapping("/callback")
    public Result<Map<String, Object>> callback(@RequestBody(required = false) Map<String, Object> body) {
        String code = text(body, "code");
        String state = text(body, "state");
        return Result.ok(service.callback(code, state), TraceContext.getOrCreate());
    }

    @PostMapping("/refresh")
    public Result<Map<String, Object>> refresh(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.refresh(text(body, "refreshToken")), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
