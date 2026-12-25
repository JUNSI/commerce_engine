package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.adminbff.adapter.web.PermissionController;
import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import com.deepcommerce.platform.security.permission.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class PermissionCatalogStepUpTest {

    private final PermissionInterceptor interceptor = new PermissionInterceptor();

    @RestController
    static class HighRiskController {
        @RequirePermission("oc:payment:refund")
        @GetMapping("/refund")
        public void refund() {}
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private HandlerMethod handler(Class<?> type, String method) throws Exception {
        return new HandlerMethod(new HighRiskController(), type.getMethod(method));
    }

    @Test
    void catalogMarksHighRiskPermissionsForStepUp() {
        assertTrue(PermissionCatalog.requiresStepUp("oc:payment:refund"));
        assertTrue(PermissionCatalog.requiresStepUp("ic:adapter:config|oc:order:view"));
        assertFalse(PermissionCatalog.requiresStepUp("oc:order:view"));
        assertEquals("HIGH", PermissionCatalog.riskOf("oc:payment:refund"));
        assertEquals("LOW", PermissionCatalog.riskOf("oc:order:view"));
    }

    @Test
    void highRiskEndpointRequiresMfaClaim() throws Exception {
        HandlerMethod method = handler(HighRiskController.class, "refund");
        UserContext.set(UserContext.builder()
                .userId("ops-lead-1").username("lead")
                .roles(Set.of("ops_lead"))
                .mfaAuthenticated(false)
                .build());
        DcException denied = assertThrows(DcException.class, () -> interceptor.preHandle(
                new MockHttpServletRequest("POST", "/admin/api/v1/returns/1/refund"),
                new MockHttpServletResponse(), method));
        assertEquals(DcErrorCode.FORBIDDEN, denied.getErrorCode());
        assertTrue(denied.getMessage().contains("STEP_UP_REQUIRED"), denied.getMessage());

        UserContext.set(UserContext.builder()
                .userId("ops-lead-1").username("lead")
                .roles(Set.of("ops_lead"))
                .mfaAuthenticated(true)
                .build());
        assertTrue(interceptor.preHandle(
                new MockHttpServletRequest("POST", "/admin/api/v1/returns/1/refund"),
                new MockHttpServletResponse(), method));
    }

    @Test
    @SuppressWarnings("unchecked")
    void effectivePermissionsExposeRoleMatrixScopesAndStepUpList() {
        PermissionController controller = new PermissionController(
                mock(MessageSource.class), mock(AuditService.class));
        UserContext.set(UserContext.builder()
                .userId("admin-1").username("admin")
                .roles(Set.of("sys_admin"))
                .tenantId("maison-a").maisonId("maison-a")
                .workspaceId("maison-cartier").workspaceType("maison")
                .storeScope(Set.of("SH001"))
                .mfaAuthenticated(true)
                .build());
        Result<Map<String, Object>> result = controller.effectivePermissions();
        Map<String, Object> body = result.getData();
        assertEquals("admin", body.get("username"));
        assertEquals(List.of("sys_admin"), body.get("roles"));
        assertEquals(true, body.get("mfaAuthenticated"));
        List<String> effective = (List<String>) body.get("effectivePermissions");
        assertTrue(effective.contains("oc:payment:refund"));
        assertTrue(effective.contains("sc:role:edit"));
        List<Map<String, Object>> stepUps = (List<Map<String, Object>>) body.get("stepUpPermissions");
        assertTrue(stepUps.stream().anyMatch(row -> "oc:payment:refund".equals(row.get("permCode"))));
        assertEquals(List.of("SH001"), body.get("storeScope"));
    }

    @Test
    void permissionMetadataCarriesRiskAndStepUpFlags() {
        PermissionController controller = new PermissionController(
                mock(MessageSource.class), mock(AuditService.class));
        Result<PageResult<PermissionController.PermResp>> result = controller.listPermissions(null, 0, 500);
        PermissionController.PermResp refund = result.getData().getData().stream()
                .filter(p -> "oc:payment:refund".equals(p.permCode())).findFirst().orElseThrow();
        assertEquals("HIGH", refund.risk());
        assertTrue(refund.stepUpRequired());
        PermissionController.PermResp view = result.getData().getData().stream()
                .filter(p -> "oc:order:view".equals(p.permCode())).findFirst().orElseThrow();
        assertEquals("LOW", view.risk());
        assertFalse(view.stepUpRequired());
    }
}
