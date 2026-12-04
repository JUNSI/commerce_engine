package com.deepcommerce.platform.jwt;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Clock;
import java.util.function.Supplier;

/** Verifies a bearer token against a configured issuer, audience and key source. */
public final class JwtUtils {
    private static final int MAX_PUBLIC_KEYS_BYTES = 100_000;
    private JwtUtils() {
    }

    public static JWKSet readPublicKeys(Path file) {
        if (file == null || !file.isAbsolute()) {
            throw new IllegalArgumentException("Identity requires an absolute public JWKS file path");
        }
        try (var stream = Files.newInputStream(file)) {
            byte[] content = stream.readNBytes(MAX_PUBLIC_KEYS_BYTES + 1);
            if (content.length > MAX_PUBLIC_KEYS_BYTES) {
                throw new IllegalArgumentException("Public JWKS exceeds the supported size");
            }
            JWKSet keys = JWKSet.parse(new String(content, StandardCharsets.UTF_8));
            if (keys.getKeys().stream().anyMatch(JWK::isPrivate)) {
                throw new IllegalArgumentException("JWKS must contain public keys only");
            }
            return keys;
        } catch (IOException | ParseException failure) {
            throw new IllegalArgumentException("Public JWKS is unavailable or invalid");
        }
    }

    public static JWTClaimsSet verify(String authorization, Supplier<JWKSet> issuerKeys,
                                      String issuer, String audience, Clock clock) throws InvalidToken {
        if (authorization == null) {
            throw new InvalidToken("PARSE_ERROR");
        }
        String compact = authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                ? authorization.substring(7).trim() : authorization.trim();
        try {
            SignedJWT jwt = SignedJWT.parse(compact);
            String keyId = jwt.getHeader().getKeyID();
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm()) || blank(keyId)) {
                throw new InvalidToken("INVALID_SIGNATURE");
            }
            if (blank(issuer) || blank(audience)) {
                throw new InvalidToken("IDENTITY_MISCONFIGURED");
            }
            var keys = issuerKeys.get();
            if (keys == null) {
                throw new InvalidToken("IDENTITY_UNAVAILABLE");
            }
            if (!(keys.getKeyByKeyId(keyId) instanceof RSAKey key)
                    || (key.getKeyUse() != null && !KeyUse.SIGNATURE.equals(key.getKeyUse()))
                    || (key.getAlgorithm() != null && !JWSAlgorithm.RS256.equals(key.getAlgorithm()))
                    || !jwt.verify(new RSASSAVerifier(key.toRSAPublicKey()))) {
                throw new InvalidToken("INVALID_SIGNATURE");
            }

            var claims = jwt.getJWTClaimsSet();
            if (!issuer.equals(claims.getIssuer())) {
                throw new InvalidToken("INVALID_ISSUER");
            }
            if (!claims.getAudience().contains(audience)) {
                throw new InvalidToken("INVALID_AUDIENCE");
            }
            if (blank(claims.getSubject())) {
                throw new InvalidToken("INVALID_SUBJECT");
            }
            var now = clock.instant();
            var expiry = claims.getExpirationTime();
            if (expiry == null || !expiry.toInstant().isAfter(now)) {
                throw new InvalidToken("TOKEN_EXPIRED");
            }
            var notBefore = claims.getNotBeforeTime();
            if (notBefore != null && notBefore.toInstant().isAfter(now)) {
                throw new InvalidToken("TOKEN_NOT_YET_VALID");
            }
            return claims;
        } catch (ParseException e) {
            throw new InvalidToken("PARSE_ERROR");
        } catch (JOSEException e) {
            throw new InvalidToken("INVALID_SIGNATURE");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public static final class InvalidToken extends Exception {
        private InvalidToken(String reason) {
            super(reason);
        }
    }
}
