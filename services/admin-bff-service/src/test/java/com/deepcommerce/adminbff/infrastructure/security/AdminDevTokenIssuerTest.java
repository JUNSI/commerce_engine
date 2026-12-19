package com.deepcommerce.adminbff.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdminDevTokenIssuerTest {

    @Test
    void issuesSignedJwtWithMfaAndTenantClaims() throws Exception {
        AdminDevTokenIssuer issuer = new AdminDevTokenIssuer();
        ReflectionTestUtils.setField(issuer, "hmacSecret", "0123456789abcdef0123456789abcdef");
        ReflectionTestUtils.setField(issuer, "configuredIssuer", "");
        ReflectionTestUtils.setField(issuer, "devIssuer", "ce-local-dev");
        ReflectionTestUtils.setField(issuer, "configuredAudience", "");
        ReflectionTestUtils.setField(issuer, "devAudience", "admin-bff");
        ReflectionTestUtils.setField(issuer, "tenant", "maison-a");

        assertTrue(issuer.isConfigured());
        String token = issuer.issue("admin", "admin", List.of("sys_admin"), 300);

        AuthInterceptor interceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "authMode", "jwt");
        ReflectionTestUtils.setField(interceptor, "trustedHeadersEnabled", false);
        ReflectionTestUtils.setField(interceptor, "jwksUrl", "");
        ReflectionTestUtils.setField(interceptor, "issuer", "");
        ReflectionTestUtils.setField(interceptor, "audience", "");
        ReflectionTestUtils.setField(interceptor, "hmacSecret", "0123456789abcdef0123456789abcdef");
        ReflectionTestUtils.setField(interceptor, "requireMfa", true);
        interceptor.initialize();

        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/admin/api/v1/orders");
        request.addHeader("Authorization", "Bearer " + token);
        try {
            assertTrue(interceptor.preHandle(request, new org.springframework.mock.web.MockHttpServletResponse(), new Object()));
            assertEquals("admin", UserContext.get().getUserId());
            assertEquals("maison-a", UserContext.get().getTenantId());
            assertTrue(UserContext.get().hasRole("sys_admin"));
        } finally {
            UserContext.clear();
        }
    }

    @Test
    void refusesToIssueWithoutSecret() {
        AdminDevTokenIssuer issuer = new AdminDevTokenIssuer();
        ReflectionTestUtils.setField(issuer, "hmacSecret", "");
        assertFalse(issuer.isConfigured());
        assertThrows(IllegalStateException.class, () -> issuer.issue("u", "u", List.of(), 60));
    }
}
