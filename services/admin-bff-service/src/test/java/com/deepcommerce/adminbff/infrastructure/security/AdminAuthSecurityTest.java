package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AdminAuthSecurityTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private AuthInterceptor authInterceptor;
    private PermissionInterceptor permissionInterceptor;

    static class Endpoint {
        @RequirePermission("oc:order:view")
        public void secured() {}
        @RequirePermission("oc:payment:refund")
        public void refund() {}
        public void unsecured() {}
    }

    @BeforeEach
    void setUp() {
        authInterceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(authInterceptor, "authMode", "jwt");
        ReflectionTestUtils.setField(authInterceptor, "trustedHeadersEnabled", false);
        ReflectionTestUtils.setField(authInterceptor, "jwksUrl", "");
        ReflectionTestUtils.setField(authInterceptor, "issuer", "ce-local-dev");
        ReflectionTestUtils.setField(authInterceptor, "audience", "admin-bff");
        ReflectionTestUtils.setField(authInterceptor, "hmacSecret", SECRET);
        ReflectionTestUtils.setField(authInterceptor, "requireMfa", true);
        authInterceptor.initialize();
        permissionInterceptor = new PermissionInterceptor();
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private String token(List<String> roles, boolean mfa, Instant expiry) throws Exception {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
            .subject("admin-1")
            .issuer("ce-local-dev")
            .audience("admin-bff")
            .claim("roles", roles)
            .claim("tenant", "maison-a")
            .jwtID(UUID.randomUUID().toString())
            .expirationTime(Date.from(expiry));
        if (mfa) builder.claim("acr", "mfa");
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + jwt.serialize();
    }

    private HandlerMethod handler(String method) throws Exception {
        Method m = Endpoint.class.getMethod(method);
        return new HandlerMethod(new Endpoint(), m);
    }

    @Test
    void rejectsMissingOrTrustedHeadersOnlyRequest() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        req.addHeader("X-User-Id", "spoofed");
        req.addHeader("X-Roles", "sys_admin");
        assertThrows(DcException.class,
            () -> authInterceptor.preHandle(req, new MockHttpServletResponse(), handler("secured")));
    }

    @Test
    void acceptsValidMfaJwtAndEnforcesPermission() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        req.addHeader("Authorization", token(List.of("ops"), true, Instant.now().plusSeconds(300)));
        assertTrue(authInterceptor.preHandle(req, new MockHttpServletResponse(), handler("secured")));
        assertEquals("maison-a", UserContext.get().getTenantId());
        assertTrue(permissionInterceptor.preHandle(req, new MockHttpServletResponse(), handler("secured")));
        assertTrue(permissionInterceptor.preHandle(req, new MockHttpServletResponse(), handler("unsecured")));
    }

    @Test
    void rejectsTokenWithoutMfaAndExpiredToken() throws Exception {
        MockHttpServletRequest noMfa = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        noMfa.addHeader("Authorization", token(List.of("ops"), false, Instant.now().plusSeconds(300)));
        assertThrows(DcException.class,
            () -> authInterceptor.preHandle(noMfa, new MockHttpServletResponse(), handler("secured")));

        MockHttpServletRequest expired = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        expired.addHeader("Authorization", token(List.of("ops"), true, Instant.now().minusSeconds(120)));
        assertThrows(DcException.class,
            () -> authInterceptor.preHandle(expired, new MockHttpServletResponse(), handler("secured")));
    }

    @Test
    void headerModeRequiresValidGatewaySignature() throws Exception {
        AuthInterceptor headers = new AuthInterceptor();
        ReflectionTestUtils.setField(headers, "authMode", "headers");
        ReflectionTestUtils.setField(headers, "trustedHeadersEnabled", true);
        ReflectionTestUtils.setField(headers, "gatewaySecret", "gateway-test-secret-32bytes-value");
        ReflectionTestUtils.setField(headers, "gatewayMaxSkewSeconds", 300L);
        headers.initialize();

        String ts = String.valueOf(java.time.Instant.now().getEpochSecond());
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        req.addHeader("X-User-Id", "gw-user");
        req.addHeader("X-Roles", "ops");
        req.addHeader("X-CE-Tenant-Id", "maison-a");
        req.addHeader("X-Gateway-Timestamp", ts);
        String canonical = GatewayHeaderSigner.canonical("gw-user", null, "ops", "maison-a", null,
            null, null, null, "GET", "/admin/api/v1/orders", ts);
        req.addHeader("X-Gateway-Signature", GatewayHeaderSigner.sign("gateway-test-secret-32bytes-value", canonical));
        assertTrue(headers.preHandle(req, new MockHttpServletResponse(), handler("secured")));
        assertEquals("maison-a", UserContext.get().getTenantId());
        UserContext.clear();

        MockHttpServletRequest spoofed = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        spoofed.addHeader("X-User-Id", "gw-user");
        spoofed.addHeader("X-Roles", "sys_admin");
        spoofed.addHeader("X-CE-Tenant-Id", "maison-a");
        spoofed.addHeader("X-Gateway-Timestamp", ts);
        spoofed.addHeader("X-Gateway-Signature", "deadbeef");
        assertThrows(DcException.class,
            () -> headers.preHandle(spoofed, new MockHttpServletResponse(), handler("secured")));
    }

    @Test
    void rejectsInsufficientPermission() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/api/v1/orders");
        req.addHeader("Authorization", token(List.of("cs"), true, Instant.now().plusSeconds(300)));
        assertTrue(authInterceptor.preHandle(req, new MockHttpServletResponse(), handler("secured")));
        assertThrows(DcException.class,
            () -> permissionInterceptor.preHandle(req, new MockHttpServletResponse(), handler("refund")));
    }
}
