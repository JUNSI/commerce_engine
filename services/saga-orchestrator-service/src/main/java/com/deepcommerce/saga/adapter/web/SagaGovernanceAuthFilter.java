package com.deepcommerce.saga.adapter.web;

import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.role.Role;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Authenticates and authorizes direct Saga definition governance HTTP requests.
 *
 * <p>The Admin BFF forwards the verified user identity via an internal service token and
 * user headers (or forwards the original Bearer JWT). Direct requests to the orchestrator
 * port must present one of those credentials; unsigned X-User-Id/operator-body spoofing is
 * rejected while enforcement is enabled (default).</p>
 */
@Slf4j
@Component
public class SagaGovernanceAuthFilter extends OncePerRequestFilter {

    public static final String ACTOR_ATTRIBUTE = "ce.saga.governance.actor";
    public static final String ROLES_ATTRIBUTE = "ce.saga.governance.roles";
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Service-Token";

    @Value("${ce.saga.governance.auth.enabled:true}")
    private boolean authEnabled = true;

    @Value("${ce.saga.governance.internal-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalToken = "";

    @Value("${ce.auth.hmac-secret:${CE_AUTH_HMAC_SECRET:}}")
    private String hmacSecret = "";

    @Value("${ce.auth.issuer:${CE_AUTH_ISSUER:ce-local-dev}}")
    private String issuer = "ce-local-dev";

    private JwtVerifier verifier;

    @PostConstruct
    void init() {
        if (hmacSecret != null && !hmacSecret.isBlank()) {
            verifier = JwtVerifier.builder()
                    .hmacSecret(hmacSecret)
                    .issuer(issuer)
                    .requireMfa(false)
                    .requireTenant(false)
                    .clockSkew(java.time.Duration.ofSeconds(30))
                    .build();
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path != null && (path.equals("/api/v1/sagas/definitions")
                || path.startsWith("/api/v1/sagas/definitions/")));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!authEnabled) {
            String legacyActor = firstNonBlank(request.getHeader("X-Username"), request.getHeader("X-User-Id"));
            if (legacyActor != null) request.setAttribute(ACTOR_ATTRIBUTE, legacyActor);
            request.setAttribute(ROLES_ATTRIBUTE, Set.of());
            filterChain.doFilter(request, response);
            return;
        }
        ResolvedActor actor = resolveActor(request);
        if (actor == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "Authentication required for Saga definition governance");
            return;
        }
        String required = requiredPermission(request.getMethod(), request.getRequestURI());
        if (required != null && !hasPermission(actor.roles(), required)) {
            log.warn("Saga governance permission denied: actor={} roles={} required={} {} {}",
                    actor.name(), actor.roles(), required, request.getMethod(), request.getRequestURI());
            reject(response, HttpServletResponse.SC_FORBIDDEN, "Permission denied: " + required);
            return;
        }
        request.setAttribute(ACTOR_ATTRIBUTE, actor.name());
        request.setAttribute(ROLES_ATTRIBUTE, actor.roles());
        filterChain.doFilter(request, response);
    }

    private ResolvedActor resolveActor(HttpServletRequest request) {
        String suppliedInternal = request.getHeader(INTERNAL_TOKEN_HEADER);
        if (suppliedInternal != null && !suppliedInternal.isBlank()
                && internalToken != null && !internalToken.isBlank()
                && constantTimeEquals(suppliedInternal, internalToken)) {
            String actor = firstNonBlank(request.getHeader("X-Username"), request.getHeader("X-User-Id"));
            if (actor == null) return null;
            Set<String> roles = parseRoles(request.getHeader("X-User-Roles"));
            return new ResolvedActor(actor, roles);
        }
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            if (verifier == null) {
                log.warn("Saga governance JWT verification is not configured (missing signing secret)");
                return null;
            }
            try {
                JwtVerifier.VerifiedToken token = verifier.verify(authorization);
                String identity = firstNonBlank(token.username(), token.subject());
                if (identity == null) return null;
                Set<String> roles = new LinkedHashSet<>();
                if (token.roles() != null) roles.addAll(token.roles());
                return new ResolvedActor(identity, roles);
            } catch (JwtVerificationException e) {
                log.warn("Saga governance JWT rejected: {}", e.code());
                return null;
            }
        }
        return null;
    }

    private String requiredPermission(String method, String path) {
        String upper = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
        String normalized = path != null && path.length() > 1 && path.endsWith("/")
                ? path.substring(0, path.length() - 1) : path;
        if ("GET".equals(upper)) return "sc:saga:view";
        if (normalized != null && normalized.endsWith("/approve")) return "sc:saga:approve";
        if (normalized != null && (normalized.endsWith("/activate")
                || normalized.endsWith("/rollback")
                || ("DELETE".equals(upper)))) {
            return "sc:saga:activate";
        }
        return "sc:saga:edit";
    }

    private boolean hasPermission(Set<String> roles, String permission) {
        if (roles == null || roles.isEmpty()) return false;
        for (String roleKey : roles) {
            Role role = Role.fromKey(roleKey.trim());
            if (role != null && role.hasPermission(permission)) return true;
        }
        return false;
    }

    private Set<String> parseRoles(String header) {
        Set<String> roles = new LinkedHashSet<>();
        if (header == null || header.isBlank()) return roles;
        Arrays.stream(header.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .forEach(roles::add);
        return roles;
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + status + "\",\"message\":\"" + message.replace("\"", "'") + "\"}");
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private record ResolvedActor(String name, Set<String> roles) {}
}
