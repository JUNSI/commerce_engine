package com.deepcommerce.apps.commerce.identity;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommerceIdentityVerifierTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private ConfiguredCommerceIdentitySource source;
    private CommerceIdentityVerifier verifier;

    @BeforeEach
    void setUp() {
        source = new ConfiguredCommerceIdentitySource();
        verifier = new CommerceIdentityVerifier(source);
        ReflectionTestUtils.setField(verifier, "jwksUrl", "");
        ReflectionTestUtils.setField(verifier, "issuer", "ce-local-dev");
        ReflectionTestUtils.setField(verifier, "audience", "commerce-api");
        ReflectionTestUtils.setField(verifier, "hmacSecret", SECRET);
        ReflectionTestUtils.setField(verifier, "requireMfa", false);
        ReflectionTestUtils.setField(verifier, "requireTenant", true);
        ReflectionTestUtils.setField(verifier, "clockSkewSeconds", 30L);
        verifier.initialize();
    }

    private String token(String kind, String tenant, String scope, String jti) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
            .subject("svc-1")
            .issuer("ce-local-dev")
            .audience("commerce-api")
            .claim("tenant", tenant)
            .claim("kind", kind)
            .claim("scope", scope)
            .claim("roles", java.util.List.of("ops"))
            .claim("acr", "mfa")
            .issueTime(new Date())
            .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (jti != null) {
            builder.jwtID(jti);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    @Test
    void authenticatesValidServiceTokenAndRequiresScope() throws Exception {
        String auth = token("SERVICE", "maison-a", "order:write", UUID.randomUUID().toString());
        var caller = verifier.authenticateService(auth, ServiceScopeGrants.ORDER_WRITE);
        assertEquals("maison-a", caller.tenant());
        assertEquals(CommerceIdentityVerifier.Kind.SERVICE, caller.kind());
        assertThrows(IllegalArgumentException.class, () -> verifier.authenticateService(auth, "order:read"));
    }

    @Test
    void rejectsUnsignedOrForgedTokens() {
        String unsigned = "eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0.eyJzdWIiOiJ1IiwidGVuYW50IjoibWFpc29uLWEifQ.";
        assertTrue(verifier.authenticate(unsigned).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> verifier.authenticateService(unsigned));
    }

    @Test
    void rejectsRevokedToken() throws Exception {
        String jti = UUID.randomUUID().toString();
        String auth = token("SERVICE", "maison-a", "order:write", jti);
        assertTrue(verifier.authenticate(auth).isPresent());
        source.revoke(jti);
        assertTrue(verifier.authenticate(auth).isEmpty());
    }

    @Test
    void rejectsNonServiceKindForServiceAuth() throws Exception {
        String auth = token("CUSTOMER", "maison-a", "order:write", UUID.randomUUID().toString());
        assertThrows(IllegalArgumentException.class, () -> verifier.authenticateService(auth));
        assertTrue(verifier.authenticate(auth).isPresent());
    }
}
