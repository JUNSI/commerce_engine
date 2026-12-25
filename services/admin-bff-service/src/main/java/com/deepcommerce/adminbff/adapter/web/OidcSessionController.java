package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.OidcAuthService;
import com.deepcommerce.adminbff.infrastructure.security.AdminSessionRegistry;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/auth/sessions")
@RequiredArgsConstructor
public class OidcSessionController {

    private final AdminSessionRegistry sessionRegistry;
    private final OidcAuthService oidcAuthService;

    @RequirePermission("sc:role:view|sc:role:edit")
    @GetMapping
    public Result<Map<String, Object>> list() {
        UserContext ctx = UserContext.get();
        if (ctx == null) throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        List<Map<String, Object>> sessions = ctx.hasRole("sys_admin")
            ? sessionRegistry.list(null) : sessionRegistry.list(ctx.getSubjectForSessions());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subject", ctx.getUserId());
        out.put("username", ctx.getUsername());
        out.put("sessions", sessions);
        out.put("total", sessions.size());
        return Result.ok(out, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/{jti}/revoke")
    public Result<Map<String, Object>> revoke(@PathVariable String jti,
                                              @RequestBody(required = false) Map<String, Object> body) {
        UserContext ctx = UserContext.get();
        if (ctx == null) throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        List<Map<String, Object>> sessions = sessionRegistry.list(null);
        Map<String, Object> target = sessions.stream()
            .filter(s -> jti.equals(s.get("jti"))).findFirst().orElse(null);
        if (target == null) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Session not found: " + jti);
        }
        boolean own = ctx.getUserId() != null && ctx.getUserId().equals(target.get("subject"));
        if (!own && !ctx.hasRole("sys_admin")) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Cannot revoke another user's session");
        }
        String reason = body != null && body.get("reason") != null
            ? String.valueOf(body.get("reason")) : "admin session revoke";
        boolean revoked = sessionRegistry.revoke(jti, reason);
        int refreshRevoked = oidcAuthService.revokeSessionsForJti(jti, reason);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jti", jti);
        out.put("revoked", revoked || refreshRevoked > 0);
        out.put("sessionRevoked", revoked);
        out.put("refreshTokensRevoked", refreshRevoked);
        out.put("reason", reason);
        return Result.ok(out, TraceContext.getOrCreate());
    }
}
