package com.deepcommerce.common.web.ownership;

import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class OwnershipEnforcementFilterTest {

    private OwnershipEnforcementFilter filter(String mode) {
        OwnershipEnforcementFilter filter = new OwnershipEnforcementFilter();
        ReflectionTestUtils.setField(filter, "mode", mode);
        return filter;
    }

    @Test
    void enforceRejectsMissingTenantScope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter("enforce").doFilter(request, response, chain);

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("TENANT_SCOPE_REQUIRED"));
    }

    @Test
    void enforceAllowsPublicHealthPathWithoutTenant() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);
        filter("enforce").doFilter(request, response, (req, res) -> invoked.set(true));

        assertTrue(invoked.get());
        assertEquals(200, response.getStatus());
    }

    @Test
    void bindsScopeForRequestAndClearsAfter() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "maison-a");
        request.addHeader(OwnershipEnforcementFilter.HEADER_MAISON_ID, "a");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean sawScope = new AtomicBoolean(false);
        AtomicBoolean cleared = new AtomicBoolean(false);

        filter("enforce").doFilter(request, response, (req, res) -> {
            var scope = TransactionScopeContext.require();
            sawScope.set("maison-a".equals(scope.getTenantId()) && "a".equals(scope.getMaisonId()));
        });

        cleared.set(TransactionScopeContext.get().isEmpty());
        assertTrue(sawScope.get());
        assertTrue(cleared.get());
    }

    @Test
    void rejectsMalformedTenantScope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        request.addHeader(OwnershipEnforcementFilter.HEADER_TENANT_ID, "bad tenant with spaces");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter("enforce").doFilter(request, response, (req, res) -> fail("Filter should reject malformed scope"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("TENANT_SCOPE_INVALID"));
    }

    @Test
    void observeModeAllowsMissingTenant() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean(false);
        filter("observe").doFilter(request, response, (req, res) -> invoked.set(true));
        assertTrue(invoked.get());
        assertTrue(TransactionScopeContext.get().isEmpty());
    }
}
