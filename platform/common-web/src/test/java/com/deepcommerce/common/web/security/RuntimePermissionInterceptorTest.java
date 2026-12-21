package com.deepcommerce.common.web.security;

import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RuntimePermissionInterceptorTest {

    static class TestController {
        @RequirePermission("oc:order:view|av:view")
        public void allowed() {
        }
    }

    @AfterEach
    void clear() {
        VerifiedIdentityContext.clear();
    }

    private HandlerMethod handler() throws Exception {
        return new HandlerMethod(new TestController(), TestController.class.getMethod("allowed"));
    }

    @Test
    void supportsAlternativePermissionsDeclaredWithPipe() throws Exception {
        RuntimePermissionInterceptor interceptor = new RuntimePermissionInterceptor();
        MockHttpServletResponse response = new MockHttpServletResponse();
        VerifiedIdentityContext.set(new VerifiedIdentity("u1", "viewer", "maison-a", "SERVICE",
            Set.of("ops"), Set.of("order:write"), Map.of()));

        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("GET", "/api/v1/x"), response, handler());
        assertTrue(allowed);
        assertEquals(200, response.getStatus());
    }

    @Test
    void rejectsMissingPermission() throws Exception {
        RuntimePermissionInterceptor interceptor = new RuntimePermissionInterceptor();
        MockHttpServletResponse response = new MockHttpServletResponse();
        VerifiedIdentityContext.set(new VerifiedIdentity("u2", "int", "maison-a", "SERVICE",
            Set.of("integrator"), Set.of(), Map.of()));

        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("GET", "/api/v1/x"), response, handler());
        assertFalse(allowed);
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("Permission denied"));
    }
}
