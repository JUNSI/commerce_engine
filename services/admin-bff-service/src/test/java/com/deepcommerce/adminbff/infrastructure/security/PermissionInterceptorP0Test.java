package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PermissionInterceptorP0Test {

    private final PermissionInterceptor interceptor = new PermissionInterceptor();

    @RestController
    static class AnnotatedController {
        @RequirePermission("sc:role:view")
        public void roleView() {}

        @RequirePermission("sc:role:edit")
        public void roleEdit() {}

        @RequirePermission("sc:rol:view")
        public void legacyRolePrefix() {}

        @RequirePermission("sc:audit:view")
        public void auditView() {}

        @RequirePermission("sc:audit:export")
        public void auditExport() {}

        @RequirePermission("oc:order:view|dc:dashboard:view")
        public void dashboardKpi() {}

        public void unannotated() {}
    }

    static class PlainHandler {
        public void unannotated() {}
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private HandlerMethod handler(Class<?> type, String method, Object bean) throws Exception {
        return new HandlerMethod(bean, type.getMethod(method));
    }

    @Test
    void unannotatedRestControllerEndpointIsDeniedFailClosed() throws Exception {
        UserContext.set(UserContext.builder().userId("u1").roles(Set.of("sys_admin")).build());
        DcException ex = assertThrows(DcException.class, () -> interceptor.preHandle(
                new MockHttpServletRequest("GET", "/admin/api/v1/anything"),
                new MockHttpServletResponse(),
                handler(AnnotatedController.class, "unannotated", new AnnotatedController())));
        assertEquals(DcErrorCode.FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void plainNonControllerHandlerRemainsAllowed() throws Exception {
        UserContext.set(UserContext.builder().userId("u1").roles(Set.of("ops")).build());
        assertTrue(interceptor.preHandle(
                new MockHttpServletRequest("GET", "/admin/api/v1/anything"),
                new MockHttpServletResponse(),
                handler(PlainHandler.class, "unannotated", new PlainHandler())));
    }

    @Test
    void reviewModeUsesCorrectPrefixesAndGrantsReadOnlyViewsOnly() throws Exception {
        UserContext.set(UserContext.builder()
                .userId("sec-1")
                .roles(Set.of())
                .reviewMode(true)
                .build());
        AnnotatedController bean = new AnnotatedController();
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/roles"),
                new MockHttpServletResponse(), handler(AnnotatedController.class, "roleView", bean)));
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/audit-logs"),
                new MockHttpServletResponse(), handler(AnnotatedController.class, "auditView", bean)));
        assertThrows(DcException.class, () -> interceptor.preHandle(
                new MockHttpServletRequest("POST", "/admin/api/v1/roles"),
                new MockHttpServletResponse(), handler(AnnotatedController.class, "roleEdit", bean)));
        assertThrows(DcException.class, () -> interceptor.preHandle(
                new MockHttpServletRequest("GET", "/admin/api/v1/audit-logs/export"),
                new MockHttpServletResponse(), handler(AnnotatedController.class, "auditExport", bean)));
        // Wrong old prefix must not match review-mode read-only permissions.
        assertThrows(DcException.class, () -> interceptor.preHandle(
                new MockHttpServletRequest("GET", "/admin/api/v1/roles"),
                new MockHttpServletResponse(), handler(AnnotatedController.class, "legacyRolePrefix", bean)));
    }

    @Test
    void anyOfPermissionExpressionIsSupportedForKpiMismatch() throws Exception {
        UserContext.set(UserContext.builder().userId("auditor-1").roles(Set.of("auditor")).build());
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/dashboard/kpi"),
                new MockHttpServletResponse(),
                handler(AnnotatedController.class, "dashboardKpi", new AnnotatedController())));

        UserContext.set(UserContext.builder().userId("cs-1").roles(Set.of("cs")).build());
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/dashboard/kpi"),
                new MockHttpServletResponse(),
                handler(AnnotatedController.class, "dashboardKpi", new AnnotatedController())));

        UserContext.set(UserContext.builder().userId("viewer-1").roles(Set.of("viewer")).build());
        assertTrue(interceptor.preHandle(new MockHttpServletRequest("GET", "/admin/api/v1/dashboard/kpi"),
                new MockHttpServletResponse(),
                handler(AnnotatedController.class, "dashboardKpi", new AnnotatedController())));
    }
}
