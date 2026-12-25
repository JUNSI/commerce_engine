package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/identity/social-login")
@RequiredArgsConstructor
public class SocialLoginController {

    private final SocialLoginService socialLoginService;

    @RequirePermission("sc:config:view")
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(socialLoginService.status(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/authorize")
    public Result<Map<String, Object>> authorize() {
        return Result.ok(socialLoginService.authorize(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/callback")
    public Result<Map<String, Object>> callback(@RequestBody(required = false) Map<String, Object> body) {
        String code = body == null || body.get("code") == null ? null : String.valueOf(body.get("code"));
        String state = body == null || body.get("state") == null ? null : String.valueOf(body.get("state"));
        String error = body == null || body.get("error") == null ? null : String.valueOf(body.get("error"));
        return Result.ok(socialLoginService.callback(code, state, error), TraceContext.getOrCreate());
    }
}
