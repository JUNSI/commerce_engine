package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.OidcAuthService;
import com.deepcommerce.adminbff.infrastructure.security.AdminDevTokenIssuer;
import com.deepcommerce.adminbff.infrastructure.security.AdminSessionRegistry;
import com.deepcommerce.adminbff.infrastructure.security.AuthInterceptor;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * Development-mode authentication endpoint.
 *
 * <p>Only active in dev/local/test profiles. Tokens are signed HS256 JWTs verified by
 * {@code AuthInterceptor}; production uses Keycloak/OIDC JWKS.</p>
 */
@Slf4j
@RestController
@Profile({"dev", "local", "test"})
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class AuthController {

    private final AdminDevTokenIssuer tokenIssuer;
    private final AdminSessionRegistry sessionRegistry;
    private final AuthInterceptor authInterceptor;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private OidcAuthService oidcAuthService;

    @Value("${ce.admin.auth.dev-password:${CE_ADMIN_DEV_PASSWORD:}}")
    private String devPassword;

    @PostMapping("/auth/login")
    public Result<Map<String, Object>> login(@RequestBody LoginRequest req) {
        String username = req.getUsername() != null ? req.getUsername().trim() : "";
        String password = req.getPassword() != null ? req.getPassword() : "";

        if (username.isEmpty() || password.isEmpty()) {
            return Result.ok(Map.of(
                    "success", false,
                    "message", "Username and password are required"
            ), TraceContext.getOrCreate());
        }

        if (!tokenIssuer.isConfigured()) {
            return Result.ok(Map.of(
                    "success", false,
                    "message", "Dev login is disabled: CE_AUTH_HMAC_SECRET is not configured"
            ), TraceContext.getOrCreate());
        }
        if (devPassword == null || devPassword.isBlank()) {
            return Result.ok(Map.of(
                    "success", false,
                    "message", "Dev login is disabled: CE_ADMIN_DEV_PASSWORD is not configured"
            ), TraceContext.getOrCreate());
        }
        if (!MessageDigest.isEqual(
                devPassword.getBytes(StandardCharsets.UTF_8),
                password.getBytes(StandardCharsets.UTF_8))) {
            log.warn("Dev login rejected for user: {}", username);
            return Result.ok(Map.of(
                    "success", false,
                    "message", "Invalid username or password"
            ), TraceContext.getOrCreate());
        }

        List<String> roles = inferRoles(username);
        String userId = username;
        String token = tokenIssuer.issue(userId, username, roles, 86400);
        try {
            var parsed = com.nimbusds.jwt.SignedJWT.parse(token);
            var claims = parsed.getJWTClaimsSet();
            sessionRegistry.register(claims.getJWTID(), userId, username,
                claims.getExpirationTime() == null ? java.time.Instant.now().plusSeconds(86400)
                    : claims.getExpirationTime().toInstant());
        } catch (Exception ignored) {
            // token was just signed; session registration failure does not hide login result
        }
        log.info("Dev login succeeded for user: {}", userId);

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
        return switch (lower) {
            case "sys_admin" -> List.of("sys_admin");
            case "ops" -> List.of("ops");
            case "ops_lead" -> List.of("ops_lead");
            case "cs" -> List.of("cs");
            case "cs_ext" -> List.of("cs_ext");
            case "fin" -> List.of("fin");
            case "ecom_mgr" -> List.of("ecom_mgr");
            case "risk_rev" -> List.of("risk_rev");
            case "integrator" -> List.of("integrator");
            case "security" -> List.of("security");
            case "auditor" -> List.of("auditor");
            case "store_manager" -> List.of("store_manager");
            case "fraud_analyst" -> List.of("fraud_analyst");
            case "sa" -> List.of("sa");
            default -> inferLegacyRoles(lower);
        };
    }

    private List<String> inferLegacyRoles(String lower) {
        // Map legacy/local usernames onto canonical Role.java keys so every dev login is
        // resolvable by UserContext.hasPermission and matches the frontend permission model.
        if (lower.contains("admin")) {
            return List.of("sys_admin");
        }
        if (lower.contains("oc")) {
            return List.of(lower.contains("lead") || lower.contains("manager") ? "ops_lead" : "ops");
        }
        if (lower.contains("ic")) {
            return List.of("integrator");
        }
        if (lower.contains("sc")) {
            return List.of(lower.contains("security") ? "security" : "auditor");
        }
        if (lower.contains("cr")) {
            return List.of("cs");
        }
        if (lower.contains("dp")) {
            return List.of("viewer");
        }
        return List.of("viewer");
    }

    @PostMapping("/auth/logout")
    public Result<Map<String, Object>> logout(@RequestHeader(value = "Authorization", required = false) String authorization,
                                              @RequestBody(required = false) Map<String, Object> body) {
        try {
            var token = authInterceptor.verifyToken(authorization);
            String reason = body != null && body.get("reason") != null ? String.valueOf(body.get("reason")) : "logout";
            boolean revoked = token.jti() != null && sessionRegistry.revoke(token.jti(), reason);
            int refreshRevoked = oidcAuthService == null || token.jti() == null ? 0
                : oidcAuthService.revokeSessionsForJti(token.jti(), reason);
            return Result.ok(Map.of("success", true, "revoked", revoked || refreshRevoked > 0,
                    "sessionRevoked", revoked, "refreshTokensRevoked", refreshRevoked,
                    "jti", token.jti() == null ? "" : token.jti()),
                TraceContext.getOrCreate());
        } catch (RuntimeException e) {
            return Result.ok(Map.of("success", false, "message", "Invalid or expired token"), TraceContext.getOrCreate());
        }
    }

    @GetMapping("/auth/session")
    public Result<Map<String, Object>> session(@RequestHeader(value = "Authorization", required = false) String authorization) {
        var token = authInterceptor.verifyToken(authorization);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("subject", token.subject());
        out.put("username", token.username());
        out.put("tenant", token.tenant());
        out.put("jti", token.jti());
        out.put("roles", token.roles());
        out.put("sessions", sessionRegistry.list(token.subject()));
        return Result.ok(out, TraceContext.getOrCreate());
    }

    @Data
    public static class LoginRequest {
        private String username;
        private String password;
    }
}
