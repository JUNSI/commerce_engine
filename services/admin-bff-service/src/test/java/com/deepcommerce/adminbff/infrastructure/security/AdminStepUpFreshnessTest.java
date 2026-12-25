package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AdminStepUpFreshnessTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @AfterEach
    void cleanup() {
        UserContext.clear();
    }

    private AuthInterceptor interceptor() {
        AuthInterceptor interceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "authMode", "jwt");
        ReflectionTestUtils.setField(interceptor, "trustedHeadersEnabled", false);
        ReflectionTestUtils.setField(interceptor, "jwksUrl", "");
        ReflectionTestUtils.setField(interceptor, "issuer", "ce-local-dev");
        ReflectionTestUtils.setField(interceptor, "audience", "admin-bff");
        ReflectionTestUtils.setField(interceptor, "hmacSecret", SECRET);
        ReflectionTestUtils.setField(interceptor, "requireMfa", true);
        ReflectionTestUtils.setField(interceptor, "stepUpMaxAgeSeconds", 60L);
        interceptor.initialize();
        return interceptor;
    }

    private String token(long authTimeEpoch) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
            .subject("admin-1")
            .issuer("ce-local-dev")
            .audience("admin-bff")
            .claim("roles", List.of("ops_lead"))
            .claim("tenant", "maison-a")
            .claim("acr", "mfa")
            .claim("auth_time", authTimeEpoch)
            .jwtID(UUID.randomUUID().toString())
            .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    static class Endpoint {
        @RequirePermission("oc:payment:refund")
        public void refund() {}
    }

    @Test
    void staleStepUpAuthTimeIsRejectedForHighRiskAndFreshPasses() throws Exception {
        AuthInterceptor interceptor = interceptor();
        PermissionInterceptor permissions = new PermissionInterceptor();
        HandlerMethod refund = new HandlerMethod(new Endpoint(), Endpoint.class.getMethod("refund"));
        MockHttpServletRequest stale = new MockHttpServletRequest("POST", "/admin/api/v1/payments/refund");
        stale.addHeader("Authorization", token(Instant.now().minusSeconds(180).getEpochSecond()));
        assertTrue(interceptor.preHandle(stale, new MockHttpServletResponse(), refund));
        assertFalse(UserContext.get().isMfaAuthenticated(), "stale auth_time must not count as fresh step-up");
        assertThrows(DcException.class,
            () -> permissions.preHandle(stale, new MockHttpServletResponse(), refund));
        UserContext.clear();

        MockHttpServletRequest fresh = new MockHttpServletRequest("POST", "/admin/api/v1/payments/refund");
        fresh.addHeader("Authorization", token(Instant.now().getEpochSecond()));
        assertTrue(interceptor.preHandle(fresh, new MockHttpServletResponse(), refund));
        assertTrue(UserContext.get().isMfaAuthenticated());
        assertTrue(permissions.preHandle(fresh, new MockHttpServletResponse(), refund));
    }
}
