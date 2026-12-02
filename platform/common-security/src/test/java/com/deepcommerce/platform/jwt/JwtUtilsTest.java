package com.deepcommerce.platform.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUtilsTest {
    private static final String ISSUER = "https://idp.example.invalid/commerce-test";
    private static final String AUDIENCE = "commerce-test";
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static RSAKey issuerKey;
    private static RSAKey otherKey;

    @BeforeAll
    static void createDisposableKeys() throws Exception {
        issuerKey = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
        otherKey = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
    }

    @Test
    void returnsClaimsOnlyAfterVerifyingTheConfiguredIssuerAndAudience() throws Exception {
        String token = sign(claims().build(), issuerKey);
        var verified = JwtUtils.verify("Bearer " + token, JwtUtilsTest::issuerKeys, ISSUER, AUDIENCE, CLOCK);
        assertEquals("synthetic-user", verified.getSubject());
    }

    @Test
    void rejectsTokenSignedByADifferentKey() throws Exception {
        assertRefused("INVALID_SIGNATURE", sign(claims().build(), otherKey));
    }

    @Test
    void rejectsWrongIssuerAndAudience() throws Exception {
        assertRefused("INVALID_ISSUER", sign(claims().issuer("https://other.example.invalid/").build(), issuerKey));
        assertRefused("INVALID_AUDIENCE", sign(claims().audience("different-service").build(), issuerKey));
    }

    @Test
    void rejectsMissingAudienceAndSubject() throws Exception {
        assertRefused("INVALID_AUDIENCE", sign(claims().claim("aud", null).build(), issuerKey));
        assertRefused("INVALID_SUBJECT", sign(claims().subject(" ").build(), issuerKey));
    }

    @Test
    void rejectsExpiredAndFutureTokens() throws Exception {
        assertRefused("TOKEN_EXPIRED", sign(claims().expirationTime(Date.from(NOW)).build(), issuerKey));
        assertRefused("TOKEN_NOT_YET_VALID", sign(claims().notBeforeTime(Date.from(NOW.plusSeconds(1))).build(), issuerKey));
    }

    @Test
    void unavailableKeysAndMissingConfigurationFailClosed() throws Exception {
        String token = sign(claims().build(), issuerKey);
        assertEquals("IDENTITY_UNAVAILABLE", assertThrows(JwtUtils.InvalidToken.class,
                () -> JwtUtils.verify(token, () -> null, ISSUER, AUDIENCE, CLOCK)).getMessage());
        assertEquals("IDENTITY_MISCONFIGURED", assertThrows(JwtUtils.InvalidToken.class,
                () -> JwtUtils.verify(token, JwtUtilsTest::issuerKeys, ISSUER, "", CLOCK)).getMessage());
    }

    private static JWKSet issuerKeys() {
        return new JWKSet(issuerKey.toPublicJWK());
    }

    private static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer(ISSUER).audience(AUDIENCE).subject("synthetic-user")
                .expirationTime(Date.from(NOW.plusSeconds(60)));
    }

    private static String sign(JWTClaimsSet claims, RSAKey key) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static void assertRefused(String reason, String token) {
        assertEquals(reason, assertThrows(JwtUtils.InvalidToken.class,
                () -> JwtUtils.verify(token, JwtUtilsTest::issuerKeys, ISSUER, AUDIENCE, CLOCK)).getMessage());
    }
}
