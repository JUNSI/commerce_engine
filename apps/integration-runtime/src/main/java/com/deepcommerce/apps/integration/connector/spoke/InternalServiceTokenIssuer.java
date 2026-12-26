package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Issues short-lived service JWTs for integration-runtime -> commerce-runtime sync calls.
 * The secret is resolved from environment/config (never stored in code); missing secret or
 * too-short key fails closed when a sync worker attempts an outbound call.
 */
@Component
public class InternalServiceTokenIssuer {

    @Value("${ce.internal.outbound.secret:${CE_SERVICE_AUTH_HMAC_SECRET:${CE_AUTH_HMAC_SECRET:}}}")
    private String hmacSecret;

    @Value("${ce.internal.outbound.issuer:${CE_SERVICE_AUTH_ISSUER:${KEYCLOAK_ISSUER:}}}")
    private String issuer;

    @Value("${ce.internal.outbound.audience:${CE_SERVICE_AUTH_AUDIENCE:commerce-api}}")
    private String audience;

    @Value("${ce.internal.outbound.subject:integration-runtime-sync}")
    private String subject;

    @Value("${ce.internal.outbound.roles:ops}")
    private String roles;

    @Value("${ce.internal.outbound.scope:sync:write}")
    private String scope;

    @Value("${ce.internal.outbound.ttl-seconds:120}")
    private long ttlSeconds;

    public String issueBearer(String tenantId) {
        return issueBearer(tenantId, audience, scope, roles, subject);
    }

    /**
     * Issues a short-lived service JWT with explicit target audience/scope/roles/subject.
     * Used for integration-runtime -> commerce-runtime callbacks and sync handoffs.
     */
    public String issueBearer(String tenantId, String targetAudience, String targetScope,
                              String targetRoles, String targetSubject) {
        if (hmacSecret == null || hmacSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Outbound service JWT signing secret is not configured (minimum 32 bytes)");
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant is required to issue a service token");
        }
        String effectiveRoles = targetRoles == null || targetRoles.isBlank() ? roles : targetRoles;
        List<String> roleList = Arrays.stream(effectiveRoles.split(","))
            .map(String::trim).filter(s -> !s.isEmpty()).toList();
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(targetSubject == null || targetSubject.isBlank() ? subject : targetSubject)
                .issuer(issuer == null ? "" : issuer)
                .audience(targetAudience == null || targetAudience.isBlank() ? audience : targetAudience)
                .claim("preferred_username", targetSubject == null || targetSubject.isBlank() ? subject : targetSubject)
                .claim("roles", roleList)
                .claim("realm_access", java.util.Map.of("roles", roleList))
                .claim("tenant", tenantId)
                .claim("kind", "SERVICE")
                .claim("scope", targetScope == null || targetScope.isBlank() ? scope : targetScope)
                .claim("acr", "mfa")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(Math.max(ttlSeconds, 30))))
                .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(hmacSecret.getBytes(StandardCharsets.UTF_8)));
            return "Bearer " + jwt.serialize();
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Failed to issue outbound service token: " + e.getClass().getSimpleName());
        }
    }
}
