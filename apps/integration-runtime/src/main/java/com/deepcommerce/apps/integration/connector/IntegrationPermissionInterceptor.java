package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.role.Role;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Verifies the Bearer JWT and enforces {@link RequirePermission} on Integration Runtime
 * endpoints. The runtime is reached directly through the gateway, so it cannot rely on
 * admin-bff's interceptor for its own endpoint-level permissions.
 */
@Slf4j
@Component
@Profile("integration-api")
public class IntegrationPermissionInterceptor implements HandlerInterceptor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${ce.integration.auth.mode:jwt}")
    private String authMode;

    @Value("${ce.integration.auth.jwks-url:}")
    private String jwksUrl;

    @Value("${ce.integration.auth.issuer:}")
    private String issuer;

    @Value("${ce.integration.auth.audience:}")
    private String audience;

    @Value("${ce.integration.auth.hmac-secret:}")
    private String hmacSecret;

    @Value("${ce.integration.auth.require-mfa:false}")
    private boolean requireMfa;

    private JwtVerifier jwtVerifier;

    @PostConstruct
    void initialize() {
        String effectiveSecret = hmacSecret;
        if ((effectiveSecret == null || effectiveSecret.isBlank())
                && (jwksUrl == null || jwksUrl.isBlank())
                && "ce-local-dev".equals(issuer)) {
            // Local H2 verification launcher uses dev-issued HS256 tokens signed with the
            // documented local-only default. Production/Keycloak deployments configure
            // JWKS or an explicit CE_AUTH_HMAC_SECRET instead.
            effectiveSecret = "local-dev-hmac-secret-change-me-32bytes";
            log.warn("Integration runtime using local-only dev HMAC secret fallback; configure CE_AUTH_HMAC_SECRET or JWKS for non-local environments");
        }
        jwtVerifier = JwtVerifier.builder()
            .jwksUrl(jwksUrl)
            .issuer(issuer)
            .audience(audience)
            .hmacSecret(effectiveSecret)
            .requireMfa(requireMfa)
            .requireTenant(false)
            .clockSkew(Duration.ofSeconds(30))
            .build();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getMethod(), RequirePermission.class);
        if (permission == null) {
            permission = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequirePermission.class);
        }
        if (permission == null) {
            return true;
        }

        String mode = authMode == null ? "jwt" : authMode.trim().toLowerCase();
        if ("off".equals(mode)) {
            log.warn("Integration permission enforcement is disabled by ce.integration.auth.mode=off");
            return true;
        }

        String authorization = request.getHeader("Authorization");
        if (authorization == null || authorization.isBlank()) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                "Authentication required");
            return false;
        }
        try {
            JwtVerifier.VerifiedToken token = jwtVerifier.verify(authorization);
            Set<String> roles = normalizeRoles(token.roles());
            IntegrationRequestContext.Identity identity = new IntegrationRequestContext.Identity(
                token.subject(), token.username(), roles);
            if (!hasPermission(roles, permission.value())) {
                log.warn("Permission denied: user={} roles={} attempted {} {} (required={})",
                    token.subject(), roles, request.getMethod(), request.getRequestURI(), permission.value());
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                    "Permission denied: " + permission.value());
                return false;
            }
            IntegrationRequestContext.set(identity);
            return true;
        } catch (JwtVerificationException e) {
            log.warn("Integration authentication rejected: {} for {} {}",
                e.code(), request.getMethod(), request.getRequestURI());
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                "Authentication required: " + e.code());
            return false;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        IntegrationRequestContext.clear();
    }

    private static Set<String> normalizeRoles(Set<String> rawRoles) {
        Set<String> normalized = new LinkedHashSet<>();
        if (rawRoles == null) return normalized;
        for (String role : rawRoles) {
            if (role == null || role.isBlank()) continue;
            normalized.add("SUPER_ADMIN".equalsIgnoreCase(role) ? "sys_admin" : role);
        }
        return normalized;
    }

    private static boolean hasPermission(Set<String> roles, String permission) {
        for (String roleKey : roles) {
            Role role = Role.fromKey(roleKey);
            if (role != null && role.hasPermission(permission)) {
                return true;
            }
        }
        return false;
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(MAPPER.writeValueAsString(
            Result.error(code, message, TraceContext.getOrCreate())));
    }
}
