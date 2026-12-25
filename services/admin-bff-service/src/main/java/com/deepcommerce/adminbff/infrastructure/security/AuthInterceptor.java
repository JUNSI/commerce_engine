package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Populates {@link UserContext}.
 *
 * <p>Default mode is {@code jwt}: the request must carry a signed and verified Bearer JWT.
 * The legacy {@code headers} mode (trusting X-User-Id/X-Roles injected by a private gateway)
 * is only available when explicitly enabled with {@code ce.admin.auth.trusted-headers=true}.</p>
 */
@Slf4j
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Value("${ce.admin.auth.mode:jwt}")
    private String authMode;

    @Value("${ce.admin.auth.trusted-headers:false}")
    private boolean trustedHeadersEnabled;

    @Value("${ce.admin.auth.jwks-url:${KEYCLOAK_JWKS_URL:}}")
    private String jwksUrl;

    @Value("${ce.admin.auth.issuer:${KEYCLOAK_ISSUER:${ce.admin.auth.dev-issuer:ce-local-dev}}}")
    private String issuer;

    @Value("${ce.admin.auth.audience:${CE_ADMIN_AUDIENCE:}}")
    private String audience;

    @Value("${ce.admin.auth.dev-issuer:ce-local-dev}")
    private String devIssuer;

    @Value("${ce.admin.auth.hmac-secret:${CE_AUTH_HMAC_SECRET:}}")
    private String hmacSecret;

    @Value("${ce.admin.auth.require-mfa:true}")
    private boolean requireMfa;

    @Value("${ce.admin.auth.step-up-max-age-seconds:300}")
    private long stepUpMaxAgeSeconds;

    @Value("${ce.admin.auth.session-registry.enabled:true}")
    private boolean sessionRegistryEnabled;

    @Value("${ce.admin.auth.gateway-secret:${CE_GATEWAY_HMAC_SECRET:}}")
    private String gatewaySecret;

    @Value("${ce.admin.auth.gateway-max-skew-seconds:300}")
    private long gatewayMaxSkewSeconds;

    @Value("${ce.admin.identity.revocation.enabled:false}")
    private boolean revocationEnabled;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.deepcommerce.adminbff.domain.security.RevokedIdentityRepository revokedIdentityRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AdminSessionRegistry sessionRegistry;

    private JwtVerifier jwtVerifier;

    @PostConstruct
    void initialize() {
        String effectiveIssuer = issuer == null || issuer.isBlank() ? devIssuer : issuer;
        jwtVerifier = JwtVerifier.builder()
            .jwksUrl(jwksUrl)
            .issuer(effectiveIssuer)
            .audience(audience)
            .hmacSecret(hmacSecret)
            .requireMfa(requireMfa)
            .requireTenant(false)
            .clockSkew(Duration.ofSeconds(30))
            .build();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String mode = authMode == null ? "jwt" : authMode.trim().toLowerCase();
        if ("headers".equals(mode) && trustedHeadersEnabled) {
            return populateFromTrustedHeaders(request);
        }
        if ("headers".equals(mode) && !trustedHeadersEnabled) {
            log.warn("Admin auth headers mode is disabled without ce.admin.auth.trusted-headers=true");
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication mode is not enabled");
        }

        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        try {
            JwtVerifier.VerifiedToken token = jwtVerifier.verify(authorization);
            if (revocationEnabled && revokedIdentityRepository != null
                    && (isRevoked(token.subject(), token.username()))) {
                log.warn("Admin authentication rejected: identity revoked for subject={}", token.subject());
                throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required: identity revoked");
            }
            if (sessionRegistryEnabled && sessionRegistry != null) {
                if (token.jti() != null && sessionRegistry.isRevoked(token.jti())) {
                    throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required: session revoked");
                }
                if (token.jti() != null) {
                    sessionRegistry.register(token.jti(), token.subject(), token.username(),
                        token.claims().get("exp") instanceof java.util.Date d ? d.toInstant()
                            : token.claims().get("exp") instanceof Number n ? Instant.ofEpochSecond(n.longValue())
                            : Instant.now().plusSeconds(3600));
                }
            }
            Set<String> roles = normalizeRoles(token.roles());
            UserContext ctx = UserContext.builder()
                .userId(token.subject())
                .username(token.username() != null ? token.username() : token.subject())
                .roles(roles)
                .scopes(token.scopes())
                .storeScope(extractStringSet(token, "store_scope"))
                .channelScope(extractStringSet(token, "channel_scope"))
                .brandScope(extractStringSet(token, "brand_scope"))
                .sellingEntityScope(extractStringSet(token, "selling_entity_scope"))
                .regionScope(extractStringSet(token, "region_scope"))
                .fieldScope(extractStringSet(token, "field_scope"))
                .tenantId(token.tenant())
                .maisonId(blankToNull(token.claims().get("maison") != null ? String.valueOf(token.claims().get("maison")) : null))
                .workspaceId(blankToNull(claimString(token, "workspaceId") != null
                        ? claimString(token, "workspaceId") : request.getHeader("X-CE-Workspace-Id")))
                .workspaceType(blankToNull(claimString(token, "workspaceType")))
                .mfaAuthenticated(isMfaToken(token))
                .build();
            UserContext.set(ctx);
            return true;
        } catch (JwtVerificationException e) {
            log.warn("Admin authentication rejected: {} for {} {}", e.code(), request.getMethod(), request.getRequestURI());
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required: " + e.code());
        }
    }

    private boolean populateFromTrustedHeaders(HttpServletRequest request) {
        if (gatewaySecret == null || gatewaySecret.isBlank()) {
            log.warn("Trusted gateway header mode requires ce.admin.auth.gateway-secret / CE_GATEWAY_HMAC_SECRET");
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Gateway header authentication is not configured");
        }
        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        String timestamp = request.getHeader("X-Gateway-Timestamp");
        String signature = request.getHeader("X-Gateway-Signature");
        if (timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Signed gateway headers are required");
        }
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestamp.trim());
            if (timestampSeconds > 10_000_000_000L) {
                timestampSeconds = timestampSeconds / 1000L;
            }
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid gateway timestamp");
        }
        long now = java.time.Instant.now().getEpochSecond();
        if (Math.abs(now - timestampSeconds) > Math.max(gatewayMaxSkewSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Gateway signature timestamp is outside the allowed window");
        }
        String canonical = GatewayHeaderSigner.canonical(
            userId,
            request.getHeader("X-Username"),
            request.getHeader("X-Roles"),
            request.getHeader("X-CE-Tenant-Id"),
            request.getHeader("X-CE-Maison-Id"),
            request.getHeader("X-Store-Scope"),
            request.getHeader("X-Channel-Scope"),
            request.getHeader("X-Brand-Scope"),
            request.getMethod(),
            request.getRequestURI(),
            timestamp.trim());
        if (!GatewayHeaderSigner.verify(gatewaySecret, canonical, signature)) {
            log.warn("Rejected trusted gateway headers with invalid signature for {} {}", request.getMethod(), request.getRequestURI());
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid gateway header signature");
        }
        Set<String> roles = normalizeRoles(parseSet(request.getHeader("X-Roles")));
        UserContext ctx = UserContext.builder()
            .userId(userId)
            .username(request.getHeader("X-Username"))
            .roles(roles)
            .storeScope(parseSet(request.getHeader("X-Store-Scope")))
            .channelScope(parseSet(request.getHeader("X-Channel-Scope")))
            .brandScope(parseSet(request.getHeader("X-Brand-Scope")))
            .sellingEntityScope(parseSet(request.getHeader("X-Selling-Entity-Scope")))
            .regionScope(parseSet(request.getHeader("X-Region-Scope")))
            .fieldScope(parseSet(request.getHeader("X-Field-Scope")))
            .tenantId(request.getHeader("X-CE-Tenant-Id"))
            .maisonId(blankToNull(request.getHeader("X-CE-Maison-Id")))
            .workspaceId(blankToNull(request.getHeader("X-CE-Workspace-Id")))
            .workspaceType(blankToNull(request.getHeader("X-CE-Workspace-Type")))
            .reviewMode("true".equalsIgnoreCase(request.getHeader("X-Review-Mode")))
            .reviewModeExpiry(request.getHeader("X-Review-Mode-Expiry"))
            .build();
        UserContext.set(ctx);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }

    private Set<String> parseSet(String header) {
        if (header == null || header.isBlank()) return Collections.emptySet();
        return Arrays.stream(header.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    private Set<String> normalizeRoles(Set<String> rawRoles) {
        if (rawRoles == null) {
            return Collections.emptySet();
        }
        return rawRoles.stream()
            .map(r -> "SUPER_ADMIN".equalsIgnoreCase(r) ? "sys_admin" : r)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private boolean isRevoked(String subject, String username) {
        if (subject != null && !subject.isBlank() && revokedIdentityRepository.existsBySubject(subject)) {
            return true;
        }
        return username != null && !username.isBlank() && revokedIdentityRepository.existsByUsername(username);
    }

    private boolean isMfaToken(JwtVerifier.VerifiedToken token) {
        if (!mfaClaimPresent(token)) return false;
        if (!stepUpFresh(token)) return false;
        return true;
    }

    private boolean mfaClaimPresent(JwtVerifier.VerifiedToken token) {
        Object acr = token.claims().get("acr");
        if (acr != null && String.valueOf(acr).toLowerCase(java.util.Locale.ROOT).contains("mfa")) {
            return true;
        }
        for (String claimName : new String[]{"amr", "step_up"}) {
            Object value = token.claims().get(claimName);
            if (value instanceof java.util.Collection<?> collection) {
                for (Object item : collection) {
                    String normalized = item == null ? "" : String.valueOf(item).toLowerCase(java.util.Locale.ROOT);
                    if (normalized.contains("mfa") || normalized.equals("otp")) {
                        return true;
                    }
                }
            } else if (value != null) {
                String normalized = String.valueOf(value).toLowerCase(java.util.Locale.ROOT);
                if (normalized.contains("mfa") || normalized.equals("otp") || normalized.equals("true")) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean stepUpFresh(JwtVerifier.VerifiedToken token) {
        Object raw = token.claims().get("auth_time");
        if (raw == null) return true; // legacy/OIDC tokens without auth_time remain compatible; freshness applies when present
        long authEpoch;
        try {
            if (raw instanceof java.util.Date d) {
                authEpoch = d.toInstant().getEpochSecond();
            } else if (raw instanceof Number n) {
                authEpoch = n.longValue();
                if (authEpoch > 10_000_000_000L) authEpoch = authEpoch / 1000L;
            } else {
                String text = String.valueOf(raw).trim();
                authEpoch = Long.parseLong(text);
                if (authEpoch > 10_000_000_000L) authEpoch = authEpoch / 1000L;
            }
        } catch (Exception e) {
            return false;
        }
        long maxAge = Math.max(stepUpMaxAgeSeconds, 30);
        return Instant.now().getEpochSecond() - authEpoch <= maxAge;
    }

    public JwtVerifier.VerifiedToken verifyToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        if (jwtVerifier == null) initialize();
        try {
            return jwtVerifier.verify(authorization);
        } catch (JwtVerificationException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required: " + e.code());
        }
    }

    private String claimString(JwtVerifier.VerifiedToken token, String claim) {
        Object value = token.claims().get(claim);
        return value == null ? null : String.valueOf(value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private Set<String> extractStringSet(JwtVerifier.VerifiedToken token, String claim) {
        Object value = token.claims().get(claim);
        if (value instanceof java.util.Collection<?> collection) {
            return collection.stream().map(Object::toString).collect(Collectors.toSet());
        }
        if (value instanceof String s && !s.isBlank()) {
            return Arrays.stream(s.split(",")).map(String::trim).filter(v -> !v.isEmpty()).collect(Collectors.toSet());
        }
        return Collections.emptySet();
    }
}
