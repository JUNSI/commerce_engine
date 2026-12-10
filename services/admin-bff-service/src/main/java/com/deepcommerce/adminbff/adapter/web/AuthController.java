package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Development-mode authentication endpoints.
 *
 * NOTE: These endpoints are intended for local development and testing only.
 * Production environments should use a proper OIDC / Keycloak integration.
 * The auth-forwarder-service validates JWT tokens against Keycloak JWKS.
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
public class AuthController {

    @PostMapping("/auth/login")
    public Result<Map<String, Object>> login(@RequestBody LoginRequest req) {
        String username = req.getUsername() != null ? req.getUsername().trim() : "";
        String password = req.getPassword() != null ? req.getPassword() : "";

        // Simple dev-only credential check (password must not be empty)
        if (username.isEmpty() || password.isEmpty()) {
            return Result.ok(Map.of(
                    "success", false,
                    "message", "Username and password are required"
            ), TraceContext.getOrCreate());
        }

        // Infer roles from username for dev convenience
        List<String> roles = inferRoles(username);
        String userId = username;
        String token = buildSimpleJwt(userId, roles);

        log.info("Dev login success for user: {}", userId);

        return Result.ok(Map.of(
                "success", true,
                "token", token,
                "userId", userId,
                "roles", roles,
                "expiresIn", 86400
        ), TraceContext.getOrCreate());
    }

    private List<String> inferRoles(String username) {
        String lower = username.toLowerCase();
        if (lower.contains("admin")) {
            return List.of("sys_admin", "oc_manager", "ic_manager", "dp_viewer", "sc_viewer", "cr_manager");
        }
        if (lower.contains("oc")) {
            return List.of("oc_manager", "oc_viewer");
        }
        if (lower.contains("ic")) {
            return List.of("ic_manager", "ic_viewer");
        }
        if (lower.contains("sc")) {
            return List.of("sc_viewer");
        }
        if (lower.contains("cr")) {
            return List.of("cr_manager", "cr_viewer");
        }
        if (lower.contains("dp")) {
            return List.of("dp_viewer");
        }
        return List.of("viewer");
    }

    /**
     * Builds a simple unsigned JWT for development purposes.
     * The admin BFF AuthInterceptor reads X-User-Id / X-Roles headers,
     * so this token is primarily for frontend storage.
     */
    private String buildSimpleJwt(String userId, List<String> roles) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes());
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"sub\":\"" + userId + "\",\"roles\":" + rolesToJson(roles) + ",\"iat\":" + System.currentTimeMillis() / 1000 + "}").getBytes());
        return header + "." + payload + ".";
    }

    private String rolesToJson(List<String> roles) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < roles.size(); i++) {
            sb.append("\"").append(roles.get(i)).append("\"");
            if (i < roles.size() - 1) sb.append(",");
        }
        sb.append("]");
        return sb.toString();
    }

    @Data
    public static class LoginRequest {
        private String username;
        private String password;
    }
}
