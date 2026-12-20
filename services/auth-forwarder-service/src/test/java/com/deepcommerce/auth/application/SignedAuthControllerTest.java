package com.deepcommerce.auth.application;

import com.deepcommerce.auth.adapter.web.AuthController;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SignedAuthControllerTest {
    @Test
    void verifiesSignedScopesAndRejectsRevocationOnBothEndpoints() throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("test").generate();
        byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        var requests = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/keys", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                exchange.getResponseBody().write(jwks);
            }
        });
        server.start();
        try (var context = new AnnotationConfigApplicationContext()) {
            String issuer = "http://127.0.0.1:" + server.getAddress().getPort();
            context.getEnvironment().setActiveProfiles("test");
            TestPropertyValues.of("keycloak.expected.issuer=" + issuer, "keycloak.expected.audience=ce-fixture",
                    "keycloak.jwks.url=" + issuer + "/keys", "auth.mfa.required=true",
                    "ce.identity.admin-active-scope-claim=").applyTo(context);
            var redis = mock(StringRedisTemplate.class);
            when(redis.hasKey("token:blacklist:test-id")).thenReturn(false);
            context.registerBean(StringRedisTemplate.class, () -> redis);
            context.register(TokenValidator.class, AuthController.class);
            context.refresh();
            var controller = context.getBean(AuthController.class);
            var claims = new JWTClaimsSet.Builder().issuer(issuer).audience("ce-fixture").claim("typ", "Bearer").subject("test-user").jwtID("test-id")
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
            assertEquals(1, requests.get());
        } finally {
            server.stop(0);
        }
    }
}
