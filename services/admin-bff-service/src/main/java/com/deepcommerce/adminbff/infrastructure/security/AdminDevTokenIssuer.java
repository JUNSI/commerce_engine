package com.deepcommerce.adminbff.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Issues short-lived HS256 development tokens for the local/dev admin login.
 * Production profiles must use Keycloak/OIDC instead of this component.
 */
@Component
public class AdminDevTokenIssuer {

    @Value("${ce.admin.auth.hmac-secret:${CE_AUTH_HMAC_SECRET:}}")
    private String hmacSecret;

    @Value("${ce.admin.auth.issuer:}")
    private String configuredIssuer;

    @Value("${ce.admin.auth.dev-issuer:ce-local-dev}")
    private String devIssuer;

    @Value("${ce.admin.auth.audience:}")
    private String configuredAudience;

    @Value("${ce.admin.auth.dev-audience:admin-bff}")
    private String devAudience;

    @Value("${ce.admin.auth.tenant:${CE_ADMIN_DEV_TENANT:maison-a}}")
    private String tenant;

    public boolean isConfigured() {
        return hmacSecret != null && hmacSecret.getBytes(StandardCharsets.UTF_8).length >= 32;
    }

    private List<String> audiences(String configured) {
        java.util.LinkedHashSet<String> values = new java.util.LinkedHashSet<>();
        if (configured != null && !configured.isBlank()) {
            for (String part : configured.split(",")) {
                if (!part.isBlank()) values.add(part.trim());
            }
        }
        if (values.isEmpty()) values.add("admin-bff");
        values.add("commerce-api");
        values.add("payment-api");
        values.add("integration-api");
        values.add("management-api");
        return List.copyOf(values);
    }

    public String issue(String userId, String username, List<String> roles, long ttlSeconds) {
        if (!isConfigured()) {
            throw new IllegalStateException("Dev token signing secret is not configured (minimum 32 bytes)");
        }
        try {
            Instant now = Instant.now();
            String issuer = configuredIssuer == null || configuredIssuer.isBlank() ? devIssuer : configuredIssuer;
            String audience = configuredAudience == null || configuredAudience.isBlank() ? devAudience : configuredAudience;
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId)
                .issuer(issuer)
                .audience(audiences(audience))
                .claim("preferred_username", username)
                .claim("roles", roles)
                .claim("realm_access", Map.of("roles", roles))
                .claim("tenant", tenant)
                .claim("acr", "mfa")
                .claim("amr", List.of("pwd", "mfa"))
                .claim("auth_time", now.getEpochSecond())
                .claim("kind", "SERVICE")
                .claim("scope", "admin order:write policy:read")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(ttlSeconds)))
                .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(hmacSecret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to issue dev token", e);
        }
    }
}
