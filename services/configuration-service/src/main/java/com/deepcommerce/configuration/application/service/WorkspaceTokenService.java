package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.domain.entity.Workspace;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerificationException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies admin/user JWTs and issues workspace-scoped HS256 tokens for local and
 * non-production workspace switching. Production deployments can replace this with
 * an IdP token exchange while keeping the same controller contract.
 */
@Slf4j
@Component
public class WorkspaceTokenService {

    @Value("${ce.auth.hmac-secret:${CE_AUTH_HMAC_SECRET:}}")
    private String hmacSecret;

    @Value("${ce.auth.issuer:${CE_AUTH_ISSUER:ce-local-dev}}")
    private String issuer;

    @Value("${ce.auth.jwks-url:${KEYCLOAK_JWKS_URL:}}")
    private String jwksUrl;

    @Value("${ce.auth.audience:${CE_AUTH_AUDIENCE:}}")
    private String audience;

    @Value("${ce.auth.session-ttl-seconds:3600}")
    private long sessionTtlSeconds;

    private JwtVerifier verifier;

    @PostConstruct
    void init() {
        verifier = JwtVerifier.builder()
            .hmacSecret(hmacSecret)
            .jwksUrl(jwksUrl)
            .issuer(issuer)
            .audience(audience)
            .requireMfa(false)
            .requireTenant(false)
            .clockSkew(java.time.Duration.ofSeconds(30))
            .build();
    }

    public JwtVerifier.VerifiedToken verify(String authorization) {
        boolean hasVerificationKey = (hmacSecret != null && !hmacSecret.isBlank())
            || (jwksUrl != null && !jwksUrl.isBlank());
        if (authorization == null || authorization.isBlank() || !hasVerificationKey) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        try {
            return verifier.verify(authorization);
        } catch (JwtVerificationException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required: " + e.code());
        }
    }

    public String issueWorkspaceToken(JwtVerifier.VerifiedToken original, Workspace workspace) {
        if (hmacSecret == null || hmacSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Workspace token signing secret is not configured");
        }
        try {
            Instant now = Instant.now();
            List<String> roles = original.roles() == null || original.roles().isEmpty()
                ? List.of("ops") : List.copyOf(original.roles());
            JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(original.subject())
                .issuer(issuer)
                .audience(List.of("admin-bff", "commerce-api", "payment-api", "integration-api", "management-api"))
                .claim("preferred_username", original.username() != null ? original.username() : original.subject())
                .claim("roles", roles)
                .claim("realm_access", Map.of("roles", roles))
                .claim("tenant", workspace.getTenantId())
                .claim("maison", workspace.getMaisonId() == null ? "" : workspace.getMaisonId())
                .claim("workspaceId", workspace.getId())
                .claim("workspaceType", workspace.getType())
                .claim("kind", "SERVICE")
                .claim("scope", "admin order:write policy:read")
                .claim("acr", "mfa")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(Math.max(sessionTtlSeconds, 60))));
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
            jwt.sign(new MACSigner(hmacSecret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, "Failed to issue workspace token");
        }
    }
}
