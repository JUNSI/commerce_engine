package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.role.Role;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the permission matrix and ensures every admin-bff controller endpoint is
 * explicitly authorized (except auth/login and health).
 */
class ControllerAnnotationCoverageTest {

    private static final List<Class<?>> CONTROLLERS = List.of(
            AdapterProxyController.class, AdminController.class, ApiDiscoveryController.class,
            ApiProxyController.class, AvController.class, CrmProxyController.class,
            DevPortalController.class, FapiaoQueryController.class, ImportExportController.class, InitCheckController.class,
            PendingEventController.class, PermissionController.class, ReturnRefundController.class,
            ReviewModeController.class, TransformationReadinessController.class, InternalRevocationController.class
    );

    private List<String> permissionsOn(Method method, Class<?> beanType) {
        RequirePermission annotation = AnnotatedElementUtils.findMergedAnnotation(method, RequirePermission.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(beanType, RequirePermission.class);
        }
        if (annotation == null) return List.of();
        return Arrays.stream(annotation.value().split("\\|")).map(String::trim).toList();
    }

    @Test
    void everyControllerEndpointDeclaresRequirePermission() {
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                boolean isEndpoint = AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)
                        || AnnotatedElementUtils.hasAnnotation(method, GetMapping.class)
                        || AnnotatedElementUtils.hasAnnotation(method, PostMapping.class)
                        || AnnotatedElementUtils.hasAnnotation(method, PutMapping.class)
                        || AnnotatedElementUtils.hasAnnotation(method, DeleteMapping.class)
                        || AnnotatedElementUtils.hasAnnotation(method, PatchMapping.class);
                if (!isEndpoint || !java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
                if (controller == AdminController.class && "health".equals(method.getName())) continue;
                List<String> perms = permissionsOn(method, controller);
                assertFalse(perms.isEmpty(),
                        controller.getSimpleName() + "#" + method.getName() + " missing @RequirePermission");
                for (String perm : perms) {
                    assertFalse(perm.startsWith("ic:adp:"), "legacy ic:adp permission key: " + perm);
                    assertFalse(perm.isBlank());
                }
            }
        }
    }

    @Test
    void noLegacyIcAdpPermissionKeysRemainInControllers() {
        for (Class<?> controller : CONTROLLERS) {
            for (Method method : controller.getDeclaredMethods()) {
                for (String perm : permissionsOn(method, controller)) {
                    assertFalse(perm.startsWith("ic:adp:"), controller.getSimpleName() + ": " + perm);
                }
            }
        }
    }

    @Test
    void roleMatrixAlignsWithFrontendExpectedKeys() {
        assertTrue(Role.INTEGRATOR.hasPermission("ic:adapter:view"));
        assertTrue(Role.INTEGRATOR.hasPermission("ic:adapter:config"));
        assertTrue(Role.INTEGRATOR.hasPermission("ic:adapter:switch"));
        assertTrue(Role.INTEGRATOR.hasPermission("av:view"));
        assertTrue(Role.AUDITOR.hasPermission("av:view"));
        assertTrue(Role.AUDITOR.hasPermission("sc:approval:view"));
        assertTrue(Role.AUDITOR.hasPermission("sc:audit:export"));
        assertTrue(Role.OPS_LEAD.hasPermission("sc:approval:handle"));
        assertTrue(Role.FIN.hasPermission("sc:approval:handle"));
        assertTrue(Role.OPS_LEAD.hasPermission("oc:payment:handle"));
        assertTrue(Role.RISK_REV.hasPermission("oc:risk:handle"));
        assertTrue(Role.FRAUD_ANALYST.hasPermission("oc:risk:handle"));
        assertNotNull(Role.fromKey("viewer"));
        assertTrue(Role.VIEWER.hasPermission("av:view"));
        assertTrue(Role.SECURITY.hasPermission("sc:audit:export"));
        assertTrue(Role.OPS_LEAD.hasPermission("policy:release:approve"));
        assertTrue(Role.ECOMM_MGR.hasPermission("policy:release:activate"));
        assertFalse(Role.ECOMM_MGR.hasPermission("policy:release:approve"));
        assertFalse(Role.RISK_REV.hasPermission("sc:approval:handle"));
    }
}
