package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.role.Role;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PermissionControllerTest {

    private final MessageSource messageSource = mock(MessageSource.class);
    private final AuditService auditService = mock(AuditService.class);
    private final PermissionController controller = new PermissionController(messageSource, auditService);

    @Test
    void listRolesReflectsCanonicalRoleEnumReadOnly() {
        Result<PageResult<PermissionController.RoleResp>> result = controller.listRoles(0, 100);
        List<PermissionController.RoleResp> roles = result.getData().getData();
        assertEquals(Role.values().length, roles.size());
        assertEquals(Role.values().length, result.getData().getTotal());

        PermissionController.RoleResp integrator = roles.stream()
                .filter(r -> "integrator".equals(r.roleCode())).findFirst().orElseThrow();
        assertTrue(integrator.permissions().contains("ic:adapter:view"));
        assertTrue(integrator.permissions().contains("ic:adapter:config"));
        assertTrue(integrator.permissions().contains("dp:api:playground"));
        assertFalse(integrator.permissions().stream().anyMatch(p -> p.startsWith("ic:adp:")));

        PermissionController.RoleResp viewer = roles.stream()
                .filter(r -> "viewer".equals(r.roleCode())).findFirst().orElseThrow();
        assertTrue(viewer.permissions().contains("av:view"));

        PermissionController.RoleResp auditor = roles.stream()
                .filter(r -> "auditor".equals(r.roleCode())).findFirst().orElseThrow();
        assertTrue(auditor.permissions().contains("sc:approval:view"));
        assertTrue(auditor.permissions().contains("sc:audit:export"));
    }

    @Test
    void permissionsAndRoleBindingsUseSameCanonicalIds() {
        Result<PageResult<PermissionController.PermResp>> permsResult = controller.listPermissions(null, 0, 500);
        List<PermissionController.PermResp> perms = permsResult.getData().getData();
        assertTrue(perms.size() > 20);
        Map<String, Long> idByCode = perms.stream()
                .collect(Collectors.toMap(PermissionController.PermResp::permCode, PermissionController.PermResp::id));
        assertTrue(idByCode.containsKey("ic:adapter:view"));
        assertTrue(idByCode.containsKey("ic:adapter:config"));
        assertTrue(idByCode.containsKey("av:view"));
        assertTrue(idByCode.containsKey("oc:risk:handle"));
        assertTrue(idByCode.containsKey("sc:approval:handle"));
        assertTrue(idByCode.containsKey("policy:release:approve"));
        assertFalse(idByCode.keySet().stream().anyMatch(code -> code.startsWith("ic:adp:")));
        // Default page size must expose all permissions to the legacy permissions UI.
        assertEquals(perms.size(), controller.listPermissions(null, 0, 200).getData().getData().size());

        List<PermissionController.RoleResp> roles = controller.listRoles(0, 100).getData().getData();
        PermissionController.RoleResp integrator = roles.stream()
                .filter(r -> "integrator".equals(r.roleCode())).findFirst().orElseThrow();
        List<Long> boundIds = controller.listRolePermissionIds(integrator.id(), 0, 200).getData().getData();
        Set<Long> expected = Role.INTEGRATOR.getDefaultPermissions().stream()
                .filter(p -> !"*".equals(p))
                .map(idByCode::get)
                .collect(Collectors.toSet());
        assertEquals(expected, Set.copyOf(boundIds));

        PermissionController.RoleResp sysAdmin = roles.stream()
                .filter(r -> "sys_admin".equals(r.roleCode())).findFirst().orElseThrow();
        assertEquals(Role.INTEGRATOR.getDefaultPermissions().stream().filter(p -> !"*".equals(p)).count() > 0,
                controller.listRolePermissionIds(sysAdmin.id(), 0, 200).getData().getData().size() >= perms.size());
    }

    @Test
    void allDatabaseMutationsAreExplicitlyRetiredWith410() {
        assertRetired(() -> controller.createRole(new PermissionController.RoleReq("x", "x", "x")));
        assertRetired(() -> controller.updateRole(1L, new PermissionController.RoleReq("x", "x", "x")));
        assertRetired(() -> controller.deleteRole(1L));
        assertRetired(() -> controller.createPermission(new PermissionController.PermReq("x:y:z", "x", "x", "x")));
        assertRetired(() -> controller.deletePermission(1L));
        assertRetired(() -> controller.assignPermission(1L, new PermissionController.AssignReq(2L)));
        assertRetired(() -> controller.revokePermission(1L, 2L));
        verify(auditService, atLeastOnce()).recordAction(eq("RBAC"), anyString(), eq("MUTATION_REJECTED"), anyString(), eq("REJECTED"), isNull(), anyString());
    }

    private void assertRetired(Runnable action) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(410, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("read-only"), ex.getReason());
    }
}
