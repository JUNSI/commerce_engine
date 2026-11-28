package com.deepcommerce.auth.application;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.BadJWTException;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URL;
import java.text.ParseException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * JWKS token validator with acr=mfa enforcement.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenValidator {

    private final StringRedisTemplate redisTemplate;

    @Value("${keycloak.jwks.url:http://localhost:8080/realms/cn-commerce/protocol/openid-connect/certs}")
    private String jwksUrl;

    @Value("${keycloak.expected.issuer:http://localhost:8080/realms/cn-commerce}")
    private String expectedIssuer;

    @Value("${auth.mfa.required:true}")
    private boolean mfaRequired;

    private volatile JWKSet jwkSet;
    private volatile long jwkSetLoadedAt;

    public ValidationResult validate(String token) {
        try {
            SignedJWT signedJWT = SignedJWT.parse(token.replace("Bearer ", "").trim());

            // Verify signature
            if (!verifySignature(signedJWT)) {
                return ValidationResult.fail("INVALID_SIGNATURE");
            }

            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();

            // Verify issuer
            if (!expectedIssuer.equals(claims.getIssuer())) {
                return ValidationResult.fail("INVALID_ISSUER");
            }

            // Verify expiration
            Date exp = claims.getExpirationTime();
            if (exp == null || exp.before(new Date())) {
                return ValidationResult.fail("TOKEN_EXPIRED");
            }

            // Verify not-before
            Date nbf = claims.getNotBeforeTime();
            if (nbf != null && nbf.after(new Date())) {
                return ValidationResult.fail("TOKEN_NOT_YET_VALID");
            }

            // MFA check (acr claim)
            if (mfaRequired) {
                Object acr = claims.getClaim("acr");
                if (acr == null || !acr.toString().contains("mfa")) {
                    return ValidationResult.fail("MFA_REQUIRED");
                }
            }

            // Extract roles from realm_access.roles
            List<String> roles = new ArrayList<>();
            Object realmAccess = claims.getClaim("realm_access");
            if (realmAccess instanceof Map<?, ?> ra) {
                Object roleList = ra.get("roles");
                if (roleList instanceof List<?>) {
                    for (Object r : (List<?>) roleList) {
                        roles.add(r.toString());
                    }
                }
            }

            // Extract ABAC attributes from custom claims
            Set<String> storeScope = extractStringSet(claims.getClaim("store_scope"));
            Set<String> channelScope = extractStringSet(claims.getClaim("channel_scope"));
            Set<String> brandScope = extractStringSet(claims.getClaim("brand_scope"));

            // Check token blacklist (logout/revoke)
            String jti = claims.getJWTID();
            if (jti != null && Boolean.TRUE.equals(redisTemplate.hasKey("token:blacklist:" + jti))) {
                return ValidationResult.fail("TOKEN_REVOKED");
            }

            return ValidationResult.ok(
                    claims.getSubject(),
                    claims.getStringClaim("preferred_username"),
                    roles,
                    storeScope,
                    channelScope,
                    brandScope
            );

        } catch (ParseException e) {
            log.warn("Token parse error: {}", e.getMessage());
            return ValidationResult.fail("PARSE_ERROR");
        }
    }

    private boolean verifySignature(SignedJWT signedJWT) {
        try {
            JWKSet set = getJwkSet();
            if (set == null) return false;

            String keyId = signedJWT.getHeader().getKeyID();
            RSAKey rsaKey = (RSAKey) set.getKeyByKeyId(keyId);
            if (rsaKey == null) return false;

            var verifier = new com.nimbusds.jose.crypto.RSASSAVerifier(rsaKey);
            return signedJWT.verify(verifier);
        } catch (Exception e) {
            log.warn("Signature verification failed: {}", e.getMessage());
            return false;
        }
    }

    private JWKSet getJwkSet() {
        long now = System.currentTimeMillis();
        if (jwkSet != null && now - jwkSetLoadedAt < TimeUnit.MINUTES.toMillis(10)) {
            return jwkSet;
        }
        try {
            jwkSet = JWKSet.load(new URL(jwksUrl));
            jwkSetLoadedAt = now;
            return jwkSet;
        } catch (Exception e) {
            log.error("Failed to load JWKS from {}: {}", jwksUrl, e.getMessage());
            return jwkSet;
        }
    }

    @SuppressWarnings("unchecked")
    private Set<String> extractStringSet(Object claim) {
        if (claim instanceof Collection<?>) {
            return ((Collection<?>) claim).stream().map(Object::toString).collect(java.util.HashSet::new, Set::add, Set::addAll);
        }
        if (claim instanceof String s && !s.isBlank()) {
            return new java.util.HashSet<>(Arrays.asList(s.split(",")));
        }
        return java.util.Collections.emptySet();
    }

    public record ValidationResult(boolean active, String sub, String username, List<String> roles,
                                    String error, Set<String> storeScope, Set<String> channelScope, Set<String> brandScope) {
        public static ValidationResult ok(String sub, String username, List<String> roles,
                                          Set<String> storeScope, Set<String> channelScope, Set<String> brandScope) {
            return new ValidationResult(true, sub, username, roles, null, storeScope, channelScope, brandScope);
        }
        public static ValidationResult fail(String error) {
            return new ValidationResult(false, null, null, List.of(), error, Set.of(), Set.of(), Set.of());
        }
    }
}
