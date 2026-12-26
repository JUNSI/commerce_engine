package com.deepcommerce.platform.security.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Verifies signed JWT access tokens (JWKS / RSA or EC, or HMAC secret for local profiles).
 *
 * <p>Unlike a plain parse, this verifier requires a valid signature, issuer/audience,
 * expiry and not-before checks, and rejects unsigned ({@code alg:none}) tokens.</p>
 */
public final class JwtVerifier {

    public record VerifiedToken(
        String subject,
        String username,
        String tenant,
        String kind,
        String issuer,
        String audience,
        Set<String> roles,
        Set<String> scopes,
        String jti,
        boolean exportOperator,
        Map<String, Object> claims
    ) {
        public boolean hasScope(String scope) {
            return scopes.contains(scope);
        }
    }

    private final String expectedIssuer;
    private final String expectedAudience;
    private final String jwksUrl;
    private final byte[] hmacSecret;
    private final boolean requireMfa;
    private final boolean requireTenant;
    private final Duration clockSkew;
    private final Duration jwksCacheTtl;
    private final Predicate<String> revokedJti;
    private final JWKSet staticJwkSet;
    private final Object jwksLock = new Object();

    private volatile JWKSet cachedJwkSet;
    private volatile long cachedAtMillis;

    private JwtVerifier(Builder builder) {
        this.expectedIssuer = trimToNull(builder.expectedIssuer);
        this.expectedAudience = trimToNull(builder.expectedAudience);
        this.jwksUrl = trimToNull(builder.jwksUrl);
        this.hmacSecret = builder.hmacSecret == null || builder.hmacSecret.isBlank()
            ? null : builder.hmacSecret.getBytes(StandardCharsets.UTF_8);
        this.requireMfa = builder.requireMfa;
        this.requireTenant = builder.requireTenant;
        this.clockSkew = builder.clockSkew == null ? Duration.ofSeconds(30) : builder.clockSkew;
        this.jwksCacheTtl = builder.jwksCacheTtl == null ? Duration.ofMinutes(10) : builder.jwksCacheTtl;
        this.revokedJti = builder.revokedJti;
        this.staticJwkSet = builder.jwkSet;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String expectedIssuer;
        private String expectedAudience;
        private String jwksUrl;
        private String hmacSecret;
        private boolean requireMfa;
        private boolean requireTenant;
        private Duration clockSkew;
        private Duration jwksCacheTtl;
        private Predicate<String> revokedJti;
        private JWKSet jwkSet;

        public Builder issuer(String issuer) { this.expectedIssuer = issuer; return this; }
        public Builder audience(String audience) { this.expectedAudience = audience; return this; }
        public Builder jwksUrl(String jwksUrl) { this.jwksUrl = jwksUrl; return this; }
        public Builder hmacSecret(String hmacSecret) { this.hmacSecret = hmacSecret; return this; }
        public Builder requireMfa(boolean requireMfa) { this.requireMfa = requireMfa; return this; }
        public Builder requireTenant(boolean requireTenant) { this.requireTenant = requireTenant; return this; }
        public Builder clockSkew(Duration clockSkew) { this.clockSkew = clockSkew; return this; }
        public Builder jwksCacheTtl(Duration ttl) { this.jwksCacheTtl = ttl; return this; }
        public Builder revokedJti(Predicate<String> revokedJti) { this.revokedJti = revokedJti; return this; }
        public Builder jwkSet(JWKSet jwkSet) { this.jwkSet = jwkSet; return this; }
        public JwtVerifier build() { return new JwtVerifier(this); }
    }

    public VerifiedToken verify(String rawToken) throws JwtVerificationException {
        if (rawToken == null || rawToken.isBlank()) {
            throw new JwtVerificationException("TOKEN_MISSING", "Bearer token is required");
        }
        String token = rawToken.startsWith("Bearer ") || rawToken.startsWith("bearer ")
            ? rawToken.substring(7).trim() : rawToken.trim();
        if (token.isEmpty()) {
            throw new JwtVerificationException("TOKEN_MISSING", "Bearer token is empty");
        }

        SignedJWT signedJWT;
        try {
            signedJWT = SignedJWT.parse(token);
        } catch (Exception e) {
            throw new JwtVerificationException("TOKEN_MALFORMED", "Token cannot be parsed");
        }

        JWSHeader header = signedJWT.getHeader();
        JWSAlgorithm algorithm = header.getAlgorithm();
        if (algorithm == null || JWSAlgorithm.NONE.equals(algorithm) || "none".equalsIgnoreCase(algorithm.getName())) {
            throw new JwtVerificationException("UNSIGNED_TOKEN", "Unsigned tokens are not accepted");
        }

        if (!verifySignature(signedJWT, algorithm)) {
            throw new JwtVerificationException("INVALID_SIGNATURE", "JWT signature verification failed");
        }

        JWTClaimsSet claims;
        try {
            claims = signedJWT.getJWTClaimsSet();
        } catch (Exception e) {
            throw new JwtVerificationException("TOKEN_MALFORMED", "JWT claims cannot be parsed");
        }
        if (claims == null) {
            throw new JwtVerificationException("TOKEN_MALFORMED", "JWT claims are missing");
        }

        Instant now = Instant.now();
        Duration skew = clockSkew;

        if (expectedIssuer != null && !expectedIssuer.equals(claims.getIssuer())) {
            throw new JwtVerificationException("INVALID_ISSUER", "JWT issuer is not trusted");
        }

        if (expectedAudience != null) {
            List<String> audience = claims.getAudience();
            if (audience == null || !audience.contains(expectedAudience)) {
                throw new JwtVerificationException("INVALID_AUDIENCE", "JWT audience is not trusted");
            }
        }

        Date exp = claims.getExpirationTime();
        if (exp == null) {
            throw new JwtVerificationException("TOKEN_EXPIRY_MISSING", "JWT expiry is required");
        }
        if (exp.toInstant().plus(skew).isBefore(now)) {
            throw new JwtVerificationException("TOKEN_EXPIRED", "JWT is expired");
        }

        Date nbf = claims.getNotBeforeTime();
        if (nbf != null && nbf.toInstant().minus(skew).isAfter(now)) {
            throw new JwtVerificationException("TOKEN_NOT_YET_VALID", "JWT is not valid yet");
        }

        String subject = trimToNull(claims.getSubject());
        if (subject == null) {
            throw new JwtVerificationException("SUBJECT_MISSING", "JWT subject is required");
        }

        String jti = trimToNull(claims.getJWTID());
        if (jti != null && revokedJti != null && revokedJti.test(jti)) {
            throw new JwtVerificationException("TOKEN_REVOKED", "JWT has been revoked");
        }

        if (requireMfa && !hasMfa(claims)) {
            throw new JwtVerificationException("MFA_REQUIRED", "MFA authentication is required");
        }

        String tenant = trimToNull(stringClaim(claims, "tenant"));
        if (tenant == null) {
            tenant = trimToNull(stringClaim(claims, "tenant_id"));
        }
        if (requireTenant && tenant == null) {
            throw new JwtVerificationException("TENANT_MISSING", "Tenant claim is required");
        }

        String kind = trimToNull(stringClaim(claims, "kind"));
        if (kind != null) {
            kind = kind.toUpperCase();
            if (!Set.of("CUSTOMER", "GUEST", "SERVICE").contains(kind)) {
                throw new JwtVerificationException("INVALID_KIND", "JWT kind is not supported");
            }
        }

        String audience = claims.getAudience() == null || claims.getAudience().isEmpty()
            ? null : claims.getAudience().get(0);

        Map<String, Object> allClaims = new LinkedHashMap<>();
        claims.getClaims().forEach((k, v) -> allClaims.put(k, v));

        return new VerifiedToken(
            subject,
            trimToNull(stringClaim(claims, "preferred_username")),
            tenant,
            kind,
            claims.getIssuer(),
            audience,
            extractRoles(claims),
            extractScopes(claims),
            jti,
            booleanClaim(claims, "exportOperator"),
            Collections.unmodifiableMap(allClaims)
        );
    }

    public Optional<VerifiedToken> verifyQuietly(String rawToken) {
        try {
            return Optional.of(verify(rawToken));
        } catch (JwtVerificationException e) {
            return Optional.empty();
        }
    }

    private boolean verifySignature(SignedJWT signedJWT, JWSAlgorithm algorithm) {
        try {
            String algName = algorithm.getName();
            if (algName.startsWith("HS")) {
                if (hmacSecret == null || hmacSecret.length == 0) {
                    return false;
                }
                JWSVerifier verifier = new MACVerifier(hmacSecret);
                return signedJWT.verify(verifier);
            }

            if (staticJwkSet != null || jwksUrl != null) {
                JWKSet set = resolveJwkSet();
                if (set == null) {
                    return false;
                }
                String kid = signedJWT.getHeader().getKeyID();
                JWK key = kid != null ? set.getKeyByKeyId(kid)
                    : (set.getKeys().size() == 1 ? set.getKeys().get(0) : null);
                if (key == null) {
                    return false;
                }
                if (key instanceof RSAKey rsaKey) {
                    return signedJWT.verify(new RSASSAVerifier(rsaKey.toRSAPublicKey()));
                }
                if (key instanceof ECKey ecKey) {
                    return signedJWT.verify(new ECDSAVerifier(ecKey.toECPublicKey()));
                }
                return false;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private JWKSet resolveJwkSet() {
        if (staticJwkSet != null) {
            return staticJwkSet;
        }
        long now = System.currentTimeMillis();
        JWKSet cached = cachedJwkSet;
        if (cached != null && now - cachedAtMillis < jwksCacheTtl.toMillis()) {
            return cached;
        }
        synchronized (jwksLock) {
            cached = cachedJwkSet;
            if (cached != null && System.currentTimeMillis() - cachedAtMillis < jwksCacheTtl.toMillis()) {
                return cached;
            }
            try {
                JWKSet loaded = JWKSet.load(new URL(jwksUrl));
                cachedJwkSet = loaded;
                cachedAtMillis = System.currentTimeMillis();
                return loaded;
            } catch (Exception e) {
                // Stale cache is better than no verification material, but never for longer than 1 hour.
                if (cached != null && System.currentTimeMillis() - cachedAtMillis < Duration.ofHours(1).toMillis()) {
                    return cached;
                }
                return null;
            }
        }
    }

    private static boolean hasMfa(JWTClaimsSet claims) {
        Object acr = claims.getClaim("acr");
        if (acr != null && acr.toString().toLowerCase().contains("mfa")) {
            return true;
        }
        Object amr = claims.getClaim("amr");
        if (amr instanceof Collection<?> collection) {
            return collection.stream().anyMatch(v -> v != null && v.toString().toLowerCase().contains("mfa"));
        }
        if (amr instanceof String s) {
            return s.toLowerCase().contains("mfa");
        }
        return false;
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        return value == null ? null : value.toString();
    }

    private static boolean booleanClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        if (value instanceof Boolean b) {
            return b;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }

    @SuppressWarnings("unchecked")
    private static Set<String> extractRoles(JWTClaimsSet claims) {
        Set<String> roles = new LinkedHashSet<>();
        Object realmAccess = claims.getClaim("realm_access");
        if (realmAccess instanceof Map<?, ?> map) {
            Object roleList = map.get("roles");
            if (roleList instanceof Collection<?> collection) {
                for (Object r : collection) {
                    if (r != null && !r.toString().isBlank()) {
                        roles.add(r.toString());
                    }
                }
            }
        }
        addStringValues(roles, claims.getClaim("roles"));
        addStringValues(roles, claims.getClaim("authorities"));
        return Collections.unmodifiableSet(roles);
    }

    private static Set<String> extractScopes(JWTClaimsSet claims) {
        Set<String> scopes = new LinkedHashSet<>();
        addStringValues(scopes, claims.getClaim("scope"));
        addStringValues(scopes, claims.getClaim("scp"));
        addStringValues(scopes, claims.getClaim("scopes"));
        return Collections.unmodifiableSet(scopes);
    }

    private static void addStringValues(Set<String> target, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                if (item != null && !item.toString().isBlank()) {
                    target.add(item.toString().trim());
                }
            }
        } else if (value instanceof String s) {
            for (String part : s.split("[,\\s]+")) {
                if (!part.isBlank()) {
                    target.add(part.trim());
                }
            }
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
