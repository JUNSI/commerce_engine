package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationPermissionStepUpTest {

    @RestController
    static class TestController {
        @RequirePermission("ic:adapter:config")
        @GetMapping("/config")
        public void config() {}
    }

    @AfterEach
    void tearDown() {
        VerifiedIdentityContext.clear();
        IntegrationRequestContext.clear();
    }

    private String call(boolean mfa) throws Exception {
        IntegrationPermissionInterceptor interceptor = new IntegrationPermissionInterceptor();
        ReflectionTestUtils.setField(interceptor, "authMode", "jwt");
        VerifiedIdentityContext.set(new VerifiedIdentity(
                "u1", "integrator", "maison-a", "SERVICE",
                Set.of("integrator"), Set.of("admin"),
                mfa ? Map.of("acr", "mfa") : Map.of()));
        HandlerMethod handler = new HandlerMethod(new TestController(),
                TestController.class.getMethod("config"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/integrations/connectors/config/apply");
        boolean allowed = interceptor.preHandle(request, response, handler);
        return allowed ? "OK" : response.getContentAsString();
    }

    @Test
    void highRiskIntegrationOperationRequiresMfa() throws Exception {
        assertTrue(call(true).startsWith("OK"));
        String denied = call(false);
        assertTrue(denied.contains("STEP_UP_REQUIRED"), denied);
    }

    @Test
    void missingIdentityIsUnauthorized() throws Exception {
        IntegrationPermissionInterceptor interceptor = new IntegrationPermissionInterceptor();
        ReflectionTestUtils.setField(interceptor, "authMode", "jwt");
        HandlerMethod handler = new HandlerMethod(new TestController(),
                TestController.class.getMethod("config"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(new MockHttpServletRequest("POST", "/config"), response, handler);
        assertFalse(allowed);
        assertEquals(401, response.getStatus());
    }
}
