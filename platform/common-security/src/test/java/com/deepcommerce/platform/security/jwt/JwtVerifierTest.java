package com.deepcommerce.platform.security.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtVerifierTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final String ISSUER = "ce-local-dev";
    private static final String AUDIENCE = "commerce-api";

    private JwtVerifier verifier() {
        return JwtVerifier.builder()
            .issuer(ISSUER)
            .audience(AUDIENCE)
            .hmacSecret(SECRET)
            .requireMfa(false)
            .requireTenant(true)
            .build();
    }

    private String token(String tenant, String kind, String scope, Date exp, String issuer, String audience) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
            .subject("subject-1")
            .issuer(issuer)
            .audience(audience)
            .claim("tenant", tenant)
            .claim("kind", kind)
            .claim("scope", scope)
            .claim("roles", List.of("ops"))
            .claim("acr", "pwd,mfa")
            .jwtID(UUID.randomUUID().toString())
            .issueTime(new Date())
            .expirationTime(exp);
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    @Test
    void verifiesValidTokenAndExtractsClaims() throws Exception {
        String jwt = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), ISSUER, AUDIENCE);
        JwtVerifier.VerifiedToken result = verifier().verify("Bearer " + jwt);
        assertEquals("subject-1", result.subject());
        assertEquals("maison-a", result.tenant());
        assertEquals("SERVICE", result.kind());
        assertTrue(result.hasScope("order:write"));
        assertEquals(List.of("ops"), result.roles().stream().toList());
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        String jwt = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().minusSeconds(120)), ISSUER, AUDIENCE);
        JwtVerificationException ex = assertThrows(JwtVerificationException.class, () -> verifier().verify(jwt));
        assertEquals("TOKEN_EXPIRED", ex.code());
    }

    @Test
    void rejectsInvalidIssuerAndAudience() throws Exception {
        String wrongIssuer = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), "evil", AUDIENCE);
        assertEquals("INVALID_ISSUER", assertThrows(JwtVerificationException.class, () -> verifier().verify(wrongIssuer)).code());

        String wrongAudience = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), ISSUER, "other");
        assertEquals("INVALID_AUDIENCE", assertThrows(JwtVerificationException.class, () -> verifier().verify(wrongAudience)).code());
    }

    @Test
    void rejectsTamperedToken() throws Exception {
        String jwt = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), ISSUER, AUDIENCE);
        String tampered = jwt.substring(0, jwt.length() - 2) + "xx";
        assertEquals("INVALID_SIGNATURE", assertThrows(JwtVerificationException.class, () -> verifier().verify(tampered)).code());
    }

    @Test
    void rejectsUnsignedNoneToken() {
        String header = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"u\",\"tenant\":\"t\"}".getBytes(StandardCharsets.UTF_8));
        String unsigned = header + "." + payload + ".";
        JwtVerificationException ex = assertThrows(JwtVerificationException.class, () -> verifier().verify(unsigned));
        assertTrue(ex.code().equals("UNSIGNED_TOKEN") || ex.code().equals("TOKEN_MALFORMED"));
    }

    @Test
    void enforcesMfaAndTenantAndRevocation() throws Exception {
        SignedJWT noTenantJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
            .subject("s").issuer(ISSUER).audience(AUDIENCE)
            .expirationTime(Date.from(Instant.now().plusSeconds(300))).build());
        noTenantJwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        assertEquals("TENANT_MISSING", assertThrows(JwtVerificationException.class,
            () -> verifier().verify(noTenantJwt.serialize())).code());

        String valid = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), ISSUER, AUDIENCE);
        JwtVerifier revokeAll = JwtVerifier.builder()
            .issuer(ISSUER).audience(AUDIENCE).hmacSecret(SECRET).requireTenant(true)
            .revokedJti(jti -> true)
            .build();
        assertEquals("TOKEN_REVOKED", assertThrows(JwtVerificationException.class, () -> revokeAll.verify(valid)).code());

        JwtVerifier mfa = JwtVerifier.builder()
            .issuer(ISSUER).audience(AUDIENCE).hmacSecret(SECRET).requireMfa(true).requireTenant(true)
            .build();
        SignedJWT noMfaJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
            .subject("s").issuer(ISSUER).audience(AUDIENCE).claim("tenant", "maison-a")
            .expirationTime(Date.from(Instant.now().plusSeconds(300))).build());
        noMfaJwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        assertEquals("MFA_REQUIRED", assertThrows(JwtVerificationException.class,
            () -> mfa.verify(noMfaJwt.serialize())).code());
    }

    @Test
    void rejectsWrongHermeticSignatureWithAnotherSecret() throws Exception {
        String jwt = token("maison-a", "SERVICE", "order:write", Date.from(Instant.now().plusSeconds(300)), ISSUER, AUDIENCE);
        JwtVerifier other = JwtVerifier.builder()
            .issuer(ISSUER).audience(AUDIENCE).hmacSecret("ffffffffffffffffffffffffffffffff").build();
        assertEquals("INVALID_SIGNATURE", assertThrows(JwtVerificationException.class, () -> other.verify(jwt)).code());
    }

    @Test
    void verifiesRs256TokenAgainstJwksEndpoint() throws Exception {
        com.nimbusds.jose.jwk.RSAKey rsaKey = new com.nimbusds.jose.jwk.gen.RSAKeyGenerator(2048)
            .keyID("test-key-1").generate();
        com.nimbusds.jose.jwk.JWKSet jwkSet = new com.nimbusds.jose.jwk.JWKSet(rsaKey);
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
            new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] jwks = jwkSet.toString().getBytes(StandardCharsets.UTF_8);
        server.createContext("/jwks", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
        });
        server.start();
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("oidc-user")
                .issuer("https://idp.example/realms/ce")
                .audience("commerce-api")
                .claim("tenant", "maison-a")
                .claim("kind", "SERVICE")
                .claim("scope", "order:write")
                .claim("acr", "mfa")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build();
            SignedJWT signedJWT = new SignedJWT(
                new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.RS256).keyID("test-key-1").build(),
                claims);
            signedJWT.sign(new com.nimbusds.jose.crypto.RSASSASigner(rsaKey));
            JwtVerifier jwksVerifier = JwtVerifier.builder()
                .issuer("https://idp.example/realms/ce")
                .audience("commerce-api")
                .jwksUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/jwks")
                .requireMfa(true)
                .requireTenant(true)
                .build();

            JwtVerifier.VerifiedToken token = jwksVerifier.verify(signedJWT.serialize());
            assertEquals("oidc-user", token.subject());
            assertEquals("maison-a", token.tenant());
            assertTrue(token.hasScope("order:write"));
        } finally {
            server.stop(0);
        }
    }
}
