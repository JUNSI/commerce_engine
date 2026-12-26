package com.deepcommerce.auth.application;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TokenValidatorTest {

    @Test
    void invalidTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis, new MockEnvironment());
        var result = validator.validate("not-a-jwt");
        assertFalse(result.active());
        assertEquals("PARSE_ERROR", result.error());
    }

    @Test
    void malformedBearerTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis, new MockEnvironment());
        var result = validator.validate("Bearer malformed");
        assertFalse(result.active());
    }

    @Test
    void verifiedTokenIsActiveOnlyWhenOnlineStatusIsKnownAndNotRevoked() throws Exception {
        var redis = mock(StringRedisTemplate.class);
        var validator = new TokenValidator(redis, new MockEnvironment());
        String issuer = "https://idp.example.invalid/fixture";
        String audience = "ce-fixture";
        var key = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
        ReflectionTestUtils.setField(validator, "expectedIssuer", issuer);
        ReflectionTestUtils.setField(validator, "mfaRequired", true);
        ReflectionTestUtils.setField(validator, "expectedAudience", audience);
        ReflectionTestUtils.setField(validator, "jwkSet", new JWKSet(key.toPublicJWK()));
        ReflectionTestUtils.setField(validator, "jwkSetLoadedAt", System.currentTimeMillis());
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("synthetic-user").claim("typ", "Bearer")
                        .claim("acr", "mfa").jwtID("fixture-status-id").expirationTime(Date.from(Instant.now().plusSeconds(60))).build());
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

    @Test
    void liveFixtureKeysAreConsumedOnlyFromIsolatedTestConfiguration() throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
        byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        var fetches = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/keys", exchange -> {
            fetches.incrementAndGet();
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
        });
        server.start();
        try {
            String issuer = "http://127.0.0.1:" + server.getAddress().getPort();
            var claims = new JWTClaimsSet.Builder().issuer(issuer).audience("ce-fixture").subject("fixture-user")
                    .jwtID("fixture-id").expirationTime(Date.from(Instant.now().plusSeconds(60)));
            var header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build();
            var missingType = new SignedJWT(header, claims.claim("acr", "mfa").build());
            var identityToken = new SignedJWT(header, claims.claim("typ", "ID").build());
            missingType.sign(new RSASSASigner(key));
            identityToken.sign(new RSASSASigner(key));
            var valid = new SignedJWT(header, claims.claim("typ", "Bearer").build());
            var insufficient = new SignedJWT(header, claims.claim("acr", "not-mfa").build());
            valid.sign(new RSASSASigner(key));
            insufficient.sign(new RSASSASigner(key));
            var malformedScope = new SignedJWT(header, claims.claim("acr", "mfa")
                    .claim("store_scope", List.of(true)).build());
            malformedScope.sign(new RSASSASigner(key));
            String selectedClaim = "fixture-sales-scope";
            var selection = Map.of("tenant", "tenant-a", "maison", "maison-a", "market", "CN", "seller", "seller-a");
            var selected = new SignedJWT(header, claims.claim("store_scope", List.of())
                    .claim(selectedClaim, selection).build());
            selected.sign(new RSASSASigner(key));
            var malformedSelection = new SignedJWT(header, claims.claim(selectedClaim,
                    Map.of("tenant", "tenant-a", "maison", "maison-a", "market", "CN", "seller", 42)).build());
            malformedSelection.sign(new RSASSASigner(key));

            var redis = mock(StringRedisTemplate.class);
            when(redis.hasKey("token:blacklist:fixture-id")).thenReturn(false);
            var environment = new MockEnvironment();
            environment.setActiveProfiles("test", "production");
            var validator = new TokenValidator(redis, environment);
            ReflectionTestUtils.setField(validator, "expectedIssuer", issuer);
            ReflectionTestUtils.setField(validator, "expectedAudience", "ce-fixture");
            ReflectionTestUtils.setField(validator, "jwksUrl", issuer + "/keys");
            ReflectionTestUtils.setField(validator, "mfaRequired", true);

            assertEquals("IDENTITY_MISCONFIGURED", validator.validate(valid.serialize()).error());
            assertEquals(0, fetches.get());
            environment.setActiveProfiles("test");
            assertEquals("INVALID_TOKEN_TYPE", validator.validate(missingType.serialize()).error());
            assertEquals("INVALID_TOKEN_TYPE", validator.validate(identityToken.serialize()).error());
            assertTrue(validator.validate(valid.serialize()).active());
            assertEquals("MFA_REQUIRED", validator.validate(insufficient.serialize()).error());
            assertEquals("INVALID_SCOPE_CLAIM", validator.validate(malformedScope.serialize()).error());
            assertTrue(validator.validate(selected.serialize()).activeScope().isEmpty());
            ReflectionTestUtils.setField(validator, "adminActiveScopeClaim", selectedClaim);
            assertEquals(selection, AdminActiveScope.encode(validator.validate(selected.serialize()).activeScope().orElseThrow()));
            assertTrue(validator.validate(valid.serialize()).activeScope().isEmpty());
            assertTrue(validator.validate(malformedSelection.serialize()).active());
            assertTrue(validator.validate(malformedSelection.serialize()).activeScope().isEmpty());
            when(redis.hasKey("token:blacklist:fixture-id")).thenReturn(true);
            var revoked = validator.validate(selected.serialize());
            assertFalse(revoked.active());
            assertTrue(revoked.activeScope().isEmpty());
            assertEquals(1, fetches.get());
        } finally {
            server.stop(0);
        }
    }

}
