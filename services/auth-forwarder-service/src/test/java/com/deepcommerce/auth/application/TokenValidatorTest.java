package com.deepcommerce.auth.application;

import com.deepcommerce.auth.adapter.web.AuthController;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void verifiesSignedScopesAndRejectsRevocationOnBothEndpoints(@TempDir Path temp) throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("test").generate();
        var jwks = Files.writeString(temp.resolve("jwks.json"), new JWKSet(key.toPublicJWK()).toString());
        var redis = mock(StringRedisTemplate.class);
        var validator = new TokenValidator(redis);
        ReflectionTestUtils.setField(validator, "jwksUrl", jwks.toUri().toString());
        ReflectionTestUtils.setField(validator, "expectedIssuer", "test-issuer");
        ReflectionTestUtils.setField(validator, "mfaRequired", true);
        var controller = new AuthController(validator);
        var claims = new JWTClaimsSet.Builder().issuer("test-issuer").subject("test-user").jwtID("test-id")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("preferred_username", "test-name").claim("acr", "mfa")
                .claim("realm_access", Map.of("roles", List.of("reader")))
                .claim("store_scope", List.of("store-a", "store-b")).claim("channel_scope", "web,app")
                .build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        var bearer = "Bearer " + jwt.serialize();
        var response = controller.verify(bearer);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("active", true, "sub", "test-user", "username", "test-name",
                "roles", List.of("reader"), "store_scope", Set.of("store-a", "store-b"),
                "channel_scope", Set.of("web", "app"), "brand_scope", Set.of()), response.getBody());

        when(redis.hasKey("token:blacklist:test-id")).thenReturn(true);
        for (var denied : List.of(controller.verify(bearer), controller.introspect(bearer))) {
            assertEquals(401, denied.getStatusCode().value());
            assertEquals(Map.of("active", false, "error", "TOKEN_REVOKED"), denied.getBody());
        }
    }
}
