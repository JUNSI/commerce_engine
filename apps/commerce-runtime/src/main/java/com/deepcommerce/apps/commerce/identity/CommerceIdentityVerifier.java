package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Entry-point identity verifier for Commerce Runtime.
 *
 * <p>Verifies JWT signature, expiry, issuer, audience, optional MFA and tenant claims
 * through the shared {@link JwtVerifier}. A token is never trusted just because it can
 * be parsed.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceIdentityVerifier {

    public enum Kind { CUSTOMER, GUEST, SERVICE }

    public record Caller(
        String tenant,
        Kind kind,
        String issuer,
        String audience,
        String subject,
        boolean exportOperator
    ) {}

    private record Verified(Caller caller, java.util.Set<String> scopes, java.util.Set<String> roles) {}

    private final CommerceIdentitySource identitySource;

    @Value("${ce.identity.jwt.jwks-url:${KEYCLOAK_JWKS_URL:}}")
    private String jwksUrl;

    @Value("${ce.identity.jwt.issuer:${KEYCLOAK_ISSUER:}}")
    private String issuer;

    @Value("${ce.identity.jwt.audience:${CE_IDENTITY_AUDIENCE:}}")
    private String audience;

    @Value("${ce.identity.jwt.hmac-secret:${CE_IDENTITY_HMAC_SECRET:}}")
    private String hmacSecret;

    @Value("${ce.identity.jwt.require-mfa:false}")
    private boolean requireMfa;

    @Value("${ce.identity.jwt.require-tenant:true}")
    private boolean requireTenant;

    @Value("${ce.identity.jwt.clock-skew-seconds:30}")
    private long clockSkewSeconds;

    private JwtVerifier verifier;

    @jakarta.annotation.PostConstruct
    void initialize() {
        verifier = JwtVerifier.builder()
            .jwksUrl(jwksUrl)
            .issuer(issuer)
            .audience(audience)
            .hmacSecret(hmacSecret)
            .requireMfa(requireMfa)
            .requireTenant(requireTenant)
            .clockSkew(Duration.ofSeconds(Math.max(clockSkewSeconds, 0)))
            .revokedJti(jti -> !identitySource.isTokenActive(jti))
            .build();
    }

    public Optional<Caller> authenticate(String authorization) {
        return verify(authorization).map(Verified::caller);
    }

    public Caller authenticateService(String authorization) {
        return requireService(authorization, null);
    }

    public Caller authenticateService(String authorization, String requiredScope) {
        return requireService(authorization, requiredScope);
    }

    public Caller authenticateExportSubmit(String authorization) {
        Caller caller = authenticate(authorization)
            .orElseThrow(() -> new IllegalArgumentException("Authentication required"));
        if (!caller.exportOperator()) {
            throw new IllegalArgumentException("Export operator permission required");
        }
        return caller;
    }

    public boolean hasScope(String authorization, String scope) {
        return verify(authorization)
            .map(v -> v.scopes().contains(scope))
            .orElse(false);
    }

    private Caller requireService(String authorization, String requiredScope) {
        Verified verified = verify(authorization)
            .orElseThrow(() -> new IllegalArgumentException("Service authentication required"));
        if (verified.caller().kind() != Kind.SERVICE) {
            throw new IllegalArgumentException("Service authentication required");
        }
        if (requiredScope != null && !requiredScope.isBlank() && !verified.scopes().contains(requiredScope)) {
            throw new IllegalArgumentException("Service token is missing required scope: " + requiredScope);
        }
        return verified.caller();
    }

    private Optional<Verified> verify(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return Optional.empty();
        }
        try {
            JwtVerifier activeVerifier = verifier != null ? verifier : buildVerifier();
            JwtVerifier.VerifiedToken token = activeVerifier.verify(authorization);
            String tenant = token.tenant();
            if (tenant == null || tenant.isBlank()) {
                tenant = identitySource.resolveTenant(token.issuer(), token.subject()).orElse(null);
            }
            if (tenant == null || tenant.isBlank()) {
                return Optional.empty();
            }
            Kind kind = token.kind() != null ? Kind.valueOf(token.kind()) : Kind.CUSTOMER;
            Caller caller = new Caller(
                tenant,
                kind,
                token.issuer(),
                token.audience(),
                token.subject(),
                token.exportOperator()
            );
            return Optional.of(new Verified(caller, token.scopes(), token.roles()));
        } catch (JwtVerificationException e) {
            log.warn("JWT authentication failed: {}", e.code());
            return Optional.empty();
        } catch (Exception e) {
            log.warn("JWT authentication failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private synchronized JwtVerifier buildVerifier() {
        if (verifier == null) {
            verifier = JwtVerifier.builder()
                .jwksUrl(jwksUrl)
                .issuer(issuer)
                .audience(audience)
                .hmacSecret(hmacSecret)
                .requireMfa(requireMfa)
                .requireTenant(requireTenant)
                .clockSkew(Duration.ofSeconds(Math.max(clockSkewSeconds, 0)))
                .revokedJti(jti -> !identitySource.isTokenActive(jti))
                .build();
        }
        return verifier;
    }
}
