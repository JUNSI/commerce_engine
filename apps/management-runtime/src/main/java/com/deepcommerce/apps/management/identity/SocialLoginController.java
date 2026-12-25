package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/identity/social-login")
@RequiredArgsConstructor
public class SocialLoginController {

    private final SocialLoginService socialLoginService;

    @Autowired(required = false)
    private SocialAccountBindingService bindingService;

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
        Map<String, Object> result = new LinkedHashMap<>(socialLoginService.callback(code, state, error));
        String customerId = body != null && body.get("customerId") != null
            ? String.valueOf(body.get("customerId")).trim() : null;
        if (customerId != null && !customerId.isEmpty() && bindingService != null
            && Boolean.TRUE.equals(result.get("authenticated"))) {
            Map<String, Object> binding = bindingService.bind(customerId,
                String.valueOf(result.get("provider")), String.valueOf(result.get("subject")),
                null, null, (String) result.get("email"), (String) result.get("name"), true);
            result.put("autoBound", true);
            result.put("binding", binding);
        } else {
            result.put("autoBound", false);
        }
        return Result.ok(result, TraceContext.getOrCreate());
    }
}
