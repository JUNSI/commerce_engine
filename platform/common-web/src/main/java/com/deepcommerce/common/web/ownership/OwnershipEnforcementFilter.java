package com.deepcommerce.common.web.ownership;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Extracts the trusted transaction ownership scope from incoming requests and binds it to the
 * request thread. The scope is always cleared after the request completes.
 *
 * <p>Modes (D-05 gradual enforcement):</p>
 * <ul>
 *   <li>{@code off} - feature disabled, no binding or rejection.</li>
 *   <li>{@code observe} - bind when present and log missing/invalid scopes (used by legacy slices).</li>
 *   <li>{@code enforce} - require a valid signed Bearer token and reject requests whose
 *       tenant/maison headers do not match the verified token claims.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class OwnershipEnforcementFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(OwnershipEnforcementFilter.class);

    public static final String HEADER_TENANT_ID = "X-CE-Tenant-Id";
    public static final String HEADER_MAISON_ID = "X-CE-Maison-Id";
    public static final String HEADER_MARKET_ID = "X-CE-Market-Id";
    public static final String HEADER_SELLING_ENTITY_ID = "X-CE-Selling-Entity-Id";
    public static final String HEADER_CUSTOMER_ID = "X-CE-Customer-Id";
    public static final String HEADER_SESSION_ID = "X-CE-Session-Id";

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final Pattern PAYMENT_CALLBACK_PATH = Pattern.compile("^/api/v1/payments/[^/]+/callback$");

    @Value("${ce.ownership.mode:observe}")
    private String mode;

    @Value("${ce.security.require-auth:false}")
    private boolean requireAuth;

    @Autowired(required = false)
    private SiemAuditForwarder siemAudit;

    @Autowired
    private Environment environment;

    private JwtVerifier jwtVerifier;

    @PostConstruct
    void initializeVerifier() {
        if (environment == null) {
            return;
        }
        String hmacSecret = firstNonBlank(
            environment.getProperty("ce.security.jwt.hmac-secret"),
            environment.getProperty("ce.identity.jwt.hmac-secret"),
            environment.getProperty("ce.integration.auth.hmac-secret"),
            environment.getProperty("ce.auth.hmac-secret"),
            environment.getProperty("CE_IDENTITY_HMAC_SECRET"),
            environment.getProperty("CE_AUTH_HMAC_SECRET"));
        String jwksUrl = firstNonBlank(
            environment.getProperty("ce.security.jwt.jwks-url"),
            environment.getProperty("ce.identity.jwt.jwks-url"),
            environment.getProperty("ce.integration.auth.jwks-url"),
            environment.getProperty("ce.admin.auth.jwks-url"),
            environment.getProperty("KEYCLOAK_JWKS_URL"));
        String issuer = firstNonBlank(
            environment.getProperty("ce.security.jwt.issuer"),
            environment.getProperty("ce.identity.jwt.issuer"),
            environment.getProperty("ce.integration.auth.issuer"),
            environment.getProperty("ce.auth.issuer"),
            environment.getProperty("ce.admin.auth.issuer"),
            environment.getProperty("KEYCLOAK_ISSUER"));
        String audience = firstNonBlank(
            environment.getProperty("ce.security.jwt.audience"),
            environment.getProperty("ce.identity.jwt.audience"),
            environment.getProperty("ce.integration.auth.audience"),
            environment.getProperty("ce.admin.auth.audience"));
        boolean requireMfa = Boolean.parseBoolean(firstNonBlank(
            environment.getProperty("ce.security.jwt.require-mfa"),
            environment.getProperty("ce.identity.jwt.require-mfa"),
            environment.getProperty("ce.integration.auth.require-mfa"),
            "false"));
        jwtVerifier = JwtVerifier.builder()
            .hmacSecret(hmacSecret)
            .jwksUrl(jwksUrl)
            .issuer(issuer)
            .audience(audience)
            .requireMfa(requireMfa)
            .requireTenant(false)
            .clockSkew(Duration.ofSeconds(30))
            .build();
    }

    private void audit(String tenantId, HttpServletRequest http, String outcome, String detail) {
        if (siemAudit == null) {
            return;
        }
        siemAudit.emit(tenantId, http == null ? null : http.getRemoteAddr(), "HTTP_ACCESS", "HTTP",
            http == null ? null : http.getMethod() + " " + http.getRequestURI(), outcome, detail,
            TraceContext.getTraceId().orElse(null));
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest http) || !(response instanceof HttpServletResponse httpResponse)) {
            chain.doFilter(request, response);
            return;
        }

        String effectiveMode = mode == null ? "observe" : mode.trim().toLowerCase(Locale.ROOT);
        if ("off".equals(effectiveMode) && !requireAuth) {
            chain.doFilter(request, response);
            return;
        }

        // Capture trace context for every request and always clear it in finally to avoid
        // leaking a previous request's trace id across pooled servlet threads.
        TraceContext.captureIncoming(
            http.getHeader(TraceContext.TRACEPARENT_HEADER),
            http.getHeader(TraceContext.TRACE_ID_HEADER));
        httpResponse.setHeader(TraceContext.TRACEPARENT_HEADER, TraceContext.traceparent());
        httpResponse.setHeader(TraceContext.TRACE_ID_HEADER, TraceContext.traceIdHeader());

        boolean protectedPath = isProtectedPath(http);
        boolean strict = "enforce".equals(effectiveMode) || requireAuth;

        String tenantId = trimToNull(http.getHeader(HEADER_TENANT_ID));
        String maisonId = trimToNull(http.getHeader(HEADER_MAISON_ID));
        String marketId = trimToNull(http.getHeader(HEADER_MARKET_ID));
        String sellingEntityId = trimToNull(http.getHeader(HEADER_SELLING_ENTITY_ID));

        boolean validScope = tenantId != null && valid(tenantId) && validOptional(maisonId)
            && validOptional(marketId) && validOptional(sellingEntityId);

        ValidatedIdentity validated = validateAuthorization(http);

        boolean verifierConfigured = jwtVerifier != null;
        if (protectedPath && strict && verifierConfigured) {
            if (validated.error != null || validated.identity == null) {
                audit(tenantId, http, "DENY", "UNAUTHENTICATED");
                writeError(httpResponse, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                    validated.error != null ? validated.error : "Authentication required");
                return;
            }
            if (validated.identity.tenantId() != null && !validated.identity.tenantId().isBlank()
                && tenantId != null && !validated.identity.tenantId().equals(tenantId)) {
                audit(tenantId, http, "DENY", "TENANT_SCOPE_MISMATCH");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "TENANT_SCOPE_MISMATCH",
                    "Tenant header does not match authenticated caller");
                return;
            }
            String tokenMaison = validated.identity.claimAsString("maison");
            if (tokenMaison != null && !tokenMaison.isBlank() && maisonId != null && !tokenMaison.equals(maisonId)) {
                audit(tenantId, http, "DENY", "MAISON_SCOPE_MISMATCH");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "MAISON_SCOPE_MISMATCH",
                    "Maison header does not match authenticated caller");
                return;
            }
        }

        if (tenantId == null && protectedPath) {
            if (strict) {
                audit(tenantId, http, "DENY", "TENANT_SCOPE_REQUIRED");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "TENANT_SCOPE_REQUIRED",
                    "Tenant scope is required for this request");
                return;
            }
            log.warn("[Ownership] Missing tenant scope for {} {} (mode={})", http.getMethod(), http.getRequestURI(), effectiveMode);
        } else if (tenantId != null && !validScope) {
            if (strict && protectedPath) {
                audit(tenantId, http, "DENY", "TENANT_SCOPE_INVALID");
                writeError(httpResponse, HttpServletResponse.SC_FORBIDDEN, "TENANT_SCOPE_INVALID",
                    "Tenant scope contains an invalid value");
                return;
            }
            log.warn("[Ownership] Invalid tenant scope for {} {} (mode={})", http.getMethod(), http.getRequestURI(), effectiveMode);
        }

        try {
            if (validated.identity != null) {
                VerifiedIdentityContext.set(validated.identity);
            }
            if (validScope) {
                TransactionScope scope = TransactionScope.builder()
                    .tenantId(tenantId)
                    .maisonId(maisonId)
                    .marketId(marketId)
                    .sellingEntityId(sellingEntityId)
                    .build();
                TransactionScopeContext.set(scope);
                TraceContext.setTenantId(tenantId);
                String channel = trimToNull(http.getHeader("X-Channel"));
                if (channel != null) {
                    TraceContext.setChannel(channel);
                }
                String storeCode = trimToNull(http.getHeader("X-Store-Code"));
                if (storeCode != null) {
                    TraceContext.setStoreCode(storeCode);
                }
                String releaseId = trimToNull(http.getHeader("X-CE-Release-Id"));
                if (releaseId != null) {
                    TraceContext.setReleaseId(releaseId);
                }
            }
            String correlationId = trimToNull(http.getHeader("X-Correlation-Id"));
            if (correlationId != null) {
                TraceContext.setCorrelationId(correlationId);
            }
            chain.doFilter(request, response);
            int status = httpResponse.getStatus();
            String outcome = status == 401 || status == 403 || status == 429 ? "DENY" : "ALLOW";
            audit(validScope ? tenantId : "unknown", http, outcome, "status=" + status);
        } finally {
            TransactionScopeContext.clear();
            VerifiedIdentityContext.clear();
            TraceContext.clear();
        }
    }

    private ValidatedIdentity validateAuthorization(HttpServletRequest http) {
        String authorization = http.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return new ValidatedIdentity(null, null);
        }
        if (jwtVerifier == null) {
            initializeVerifier();
        }
        if (jwtVerifier == null) {
            return new ValidatedIdentity(null, "Authentication verifier is not configured");
        }
        try {
            JwtVerifier.VerifiedToken token = jwtVerifier.verify(authorization);
            return new ValidatedIdentity(VerifiedIdentity.fromToken(token), null);
        } catch (JwtVerificationException e) {
            log.warn("[Security] JWT rejected for {} {}: {}", http.getMethod(), http.getRequestURI(), e.code());
            return new ValidatedIdentity(null, "Authentication required: " + e.code());
        } catch (Exception e) {
            log.warn("[Security] JWT verification failed for {} {}: {}", http.getMethod(), http.getRequestURI(), e.getMessage());
            return new ValidatedIdentity(null, "Authentication required");
        }
    }

    private boolean isProtectedPath(HttpServletRequest http) {
        String path = http.getRequestURI();
        if (path == null) {
            return false;
        }
        if (path.startsWith("/actuator") || path.equals("/health") || path.startsWith("/health/")
            || path.equals("/error") || path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui")
            || path.startsWith("/callbacks/")
            || path.equals("/internal/audit/events")
            || path.equals("/internal/integrations/audit-events")
            || path.equals("/admin/api/v1/health")
            || path.startsWith("/admin/api/v1/auth/")
            || path.startsWith("/admin/api/v1/internal/")) {
            return false;
        }
        if (PAYMENT_CALLBACK_PATH.matcher(path).matches()) {
            return false;
        }
        return true;
    }

    private static boolean validOptional(String value) {
        return value == null || valid(value);
    }

    private static boolean valid(String value) {
        return SAFE_ID.matcher(value).matches();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }

    private record ValidatedIdentity(VerifiedIdentity identity, String error) {
    }
}
