package com.deepcommerce.auth.application;

import com.nimbusds.jose.jwk.JWKSet;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.jwt.JwtUtils;
import com.deepcommerce.platform.ownership.TransactionScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * JWKS token validator with acr=mfa enforcement.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenValidator {

    private static final int MAX_JWKS_BYTES = 100_000;
    private final StringRedisTemplate redisTemplate;
    private final Environment environment;

    @Value("${keycloak.jwks.url:}")
    private String jwksUrl;

    @Value("${keycloak.expected.issuer:}")
    private String expectedIssuer;

    @Value("${keycloak.expected.audience:}")
    private String expectedAudience;

    @Value("${auth.mfa.required:true}")
    private boolean mfaRequired;

    @Value("${ce.identity.admin-active-scope-claim:}")
    private String adminActiveScopeClaim;

    private volatile JWKSet jwkSet;
    private volatile long jwkSetLoadedAt;

    public ValidationResult validate(String token) {
        try {
            var claims = JwtUtils.verify(token, () -> {
                IdentityEndpoint.requireTrustedUri(expectedIssuer, environment);
                return getJwkSet();
            }, expectedIssuer, expectedAudience, Clock.systemUTC());

            // This Keycloak endpoint accepts access tokens only, never ID or refresh tokens.
            if (!"Bearer".equals(claims.getClaim("typ"))) {
                return ValidationResult.fail("INVALID_TOKEN_TYPE");
            }

            // MFA check (acr claim)
            if (mfaRequired) {
                Object acr = claims.getClaim("acr");
                if (!"mfa".equals(acr)) {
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
                        if (!(r instanceof String role) || role.isBlank()) {
                            return ValidationResult.fail("INVALID_ROLE_CLAIM");
                        }
                        roles.add(role);
                    }
                }
            }

            // Extract ABAC attributes from custom claims
            Set<String> storeScope = extractStringSet(claims.getClaim("store_scope"));
            Set<String> channelScope = extractStringSet(claims.getClaim("channel_scope"));
            Set<String> brandScope = extractStringSet(claims.getClaim("brand_scope"));

            // Check token blacklist (logout/revoke)
            String jti = claims.getJWTID();
            if (jti == null || jti.isBlank()) {
                return ValidationResult.fail("TOKEN_ID_REQUIRED");
            }
            Boolean revoked;
            try {
                revoked = redisTemplate.hasKey("token:blacklist:" + jti);
            } catch (DataAccessException e) {
                return ValidationResult.fail("IDENTITY_UNAVAILABLE");
            }
            if (revoked == null) {
                return ValidationResult.fail("IDENTITY_UNAVAILABLE");
            }
            if (revoked) {
                return ValidationResult.fail("TOKEN_REVOKED");
            }

            return ValidationResult.ok(
                    claims.getSubject(),
                    claims.getStringClaim("preferred_username"),
                    roles,
                    storeScope,
                    channelScope,
                    brandScope,
                    StringUtils.hasText(adminActiveScopeClaim)
                            ? AdminActiveScope.decode(claims.getClaim(adminActiveScopeClaim)) : Optional.empty()
            );

        } catch (JwtUtils.InvalidToken e) {
            return ValidationResult.fail(e.getMessage());
        } catch (ParseException e) {
            return ValidationResult.fail("PARSE_ERROR");
        } catch (InvalidScopeClaim e) {
            return ValidationResult.fail("INVALID_SCOPE_CLAIM");
        } catch (IllegalArgumentException e) {
            return ValidationResult.fail("IDENTITY_MISCONFIGURED");
        }
    }

    private JWKSet getJwkSet() {
        long now = System.currentTimeMillis();
        if (jwkSet != null && now - jwkSetLoadedAt < TimeUnit.MINUTES.toMillis(10)) {
            return jwkSet;
        }
        var endpoint = IdentityEndpoint.requireTrustedUri(jwksUrl, environment);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) endpoint.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(2_000);
            connection.setReadTimeout(2_000);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            try (var input = connection.getInputStream()) {
                byte[] data = input.readNBytes(MAX_JWKS_BYTES + 1);
                if (data.length > MAX_JWKS_BYTES) {
                    return null;
                }
                jwkSet = JWKSet.parse(new String(data, StandardCharsets.UTF_8));
            }
            jwkSetLoadedAt = now;
            return jwkSet;
        } catch (java.io.IOException | ParseException e) {
            log.warn("Identity provider keys are unavailable");
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private Set<String> extractStringSet(Object claim) throws InvalidScopeClaim {
        if (claim == null || claim instanceof String text && text.isBlank()) {
            return Set.of();
        }
        Collection<?> values;
        if (claim instanceof Collection<?> collection) {
            values = collection;
        } else if (claim instanceof String text) {
            values = Arrays.asList(text.split(",", -1));
        } else {
            throw new InvalidScopeClaim();
        }
        Set<String> scope = new HashSet<>();
        for (Object value : values) {
            if (!(value instanceof String item) || item.isBlank()) {
                throw new InvalidScopeClaim();
            }
            scope.add(item);
        }
        return Set.copyOf(scope);
    }

    private static final class InvalidScopeClaim extends Exception {
    }

    public record ValidationResult(boolean active, String sub, String username, List<String> roles,
                                    String error, Set<String> storeScope, Set<String> channelScope, Set<String> brandScope,
                                    Optional<TransactionScope> activeScope) {
        public static ValidationResult ok(String sub, String username, List<String> roles,
                                          Set<String> storeScope, Set<String> channelScope, Set<String> brandScope) {
            return ok(sub, username, roles, storeScope, channelScope, brandScope, Optional.empty());
        }

        public static ValidationResult ok(String sub, String username, List<String> roles,
                                          Set<String> storeScope, Set<String> channelScope, Set<String> brandScope,
                                          Optional<TransactionScope> activeScope) {
            return new ValidationResult(true, sub, username, roles, null, storeScope, channelScope, brandScope, activeScope);
        }
        public static ValidationResult fail(String error) {
            return new ValidationResult(false, null, null, List.of(), error, Set.of(), Set.of(), Set.of(), Optional.empty());
        }
    }
}
