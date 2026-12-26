package com.deepcommerce.common.web.ownership;

import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class OwnershipEnforcementFilterSecurityTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private OwnershipEnforcementFilter filter() {
        OwnershipEnforcementFilter filter = new OwnershipEnforcementFilter();
        MockEnvironment environment = new MockEnvironment()
            .withProperty("ce.security.jwt.hmac-secret", SECRET)
            .withProperty("ce.security.jwt.issuer", "ce-test");
        ReflectionTestUtils.setField(filter, "mode", "enforce");
        ReflectionTestUtils.setField(filter, "environment", environment);
        filter.initializeVerifier();
        return filter;
    }

    private String token(String tenant, Instant expiresAt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
            .subject("user-1")
            .issuer("ce-test")
            .audience("commerce-api")
            .claim("preferred_username", "ops-user")
            .claim("roles", List.of("ops_lead"))
            .claim("tenant", tenant)
            .claim("maison", tenant)
            .claim("kind", "SERVICE")
            .claim("scope", "order:write")
            .claim("acr", "mfa")
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(Instant.now().minusSeconds(5)))
            .expirationTime(Date.from(expiresAt))
            .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    @Test
    void strictModeRejectsMissingToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "maison-a");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, (req, res) -> fail("unauthenticated request must not proceed"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("UNAUTHORIZED"));
    }

    @Test
    void strictModeRejectsTenantHeaderMismatch() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader("Authorization", "Bearer " + token("maison-a", Instant.now().plusSeconds(300)));
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "maison-b");
        request.addHeader(OwnershipEnforcementFilter.HEADER_MAISON_ID, "maison-b");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, (req, res) -> fail("cross-tenant request must not proceed"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("TENANT_SCOPE_MISMATCH"));
    }

    @Test
    void strictModeBindsVerifiedIdentityAndClearsContexts() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader("Authorization", "Bearer " + token("maison-a", Instant.now().plusSeconds(300)));
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "maison-a");
        request.addHeader(OwnershipEnforcementFilter.HEADER_MAISON_ID, "maison-a");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean sawIdentity = new AtomicBoolean(false);

        filter().doFilter(request, response, (req, res) -> {
            assertEquals("maison-a", TransactionScopeContext.require().getTenantId());
            assertEquals("user-1", VerifiedIdentityContext.get().orElseThrow().subject());
            sawIdentity.set(true);
        });

        assertEquals(200, response.getStatus());
        assertTrue(sawIdentity.get());
        assertTrue(TransactionScopeContext.get().isEmpty());
        assertTrue(VerifiedIdentityContext.get().isEmpty());
    }

    @Test
    void strictModeRejectsExpiredToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader("Authorization", "Bearer " + token("maison-a", Instant.now().minusSeconds(120)));
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "maison-a");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, (req, res) -> fail("expired token must not proceed"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("TOKEN_EXPIRED"));
    }
}
