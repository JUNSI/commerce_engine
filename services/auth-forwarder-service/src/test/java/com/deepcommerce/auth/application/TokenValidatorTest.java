package com.deepcommerce.auth.application;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Date;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TokenValidatorTest {

    @Test
    void invalidTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis);
        var result = validator.validate("not-a-jwt");
        assertFalse(result.active());
        assertEquals("PARSE_ERROR", result.error());
    }

    @Test
    void malformedBearerTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis);
        var result = validator.validate("Bearer malformed");
        assertFalse(result.active());
    }

    @Test
    void verifiedTokenIsActiveOnlyWhenOnlineStatusIsKnownAndNotRevoked() throws Exception {
        var redis = mock(StringRedisTemplate.class);
        var validator = new TokenValidator(redis);
        String issuer = "https://idp.example.invalid/fixture";
        String audience = "ce-fixture";
        var key = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
        ReflectionTestUtils.setField(validator, "expectedIssuer", issuer);
        ReflectionTestUtils.setField(validator, "expectedAudience", audience);
        ReflectionTestUtils.setField(validator, "jwkSet", new JWKSet(key.toPublicJWK()));
        ReflectionTestUtils.setField(validator, "jwkSetLoadedAt", System.currentTimeMillis());
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("synthetic-user")
                        .jwtID("fixture-status-id").expirationTime(Date.from(Instant.now().plusSeconds(60))).build());
        jwt.sign(new RSASSASigner(key));
        String token = jwt.serialize();
        when(redis.hasKey("token:blacklist:fixture-status-id"))
                .thenReturn(false, true, (Boolean) null)
                .thenThrow(new DataAccessResourceFailureException("synthetic offline fixture"));

        var valid = validator.validate(token);
        assertTrue(valid.active());
        assertEquals("synthetic-user", valid.sub());
        assertEquals("TOKEN_REVOKED", validator.validate(token).error());
        assertEquals("IDENTITY_UNAVAILABLE", validator.validate(token).error());
        var offline = validator.validate(token);
        assertFalse(offline.active());
        assertEquals("IDENTITY_UNAVAILABLE", offline.error());
        assertTrue(offline.roles().isEmpty());
    }

}
