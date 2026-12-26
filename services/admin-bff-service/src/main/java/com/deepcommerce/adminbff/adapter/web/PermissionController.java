package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.role.Role;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Read-only, authoritative RBAC view derived from {@link Role}.
 *
 * <p>Real authorization is evaluated from JWT roles against the canonical Role enum.
 * The legacy admin-bff roles/permissions database tables are no longer writable through
 * this API (mutations are retired with 410 Gone) so DB edits cannot silently mislead
 * administrators into believing permissions changed.</p>
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class PermissionController {

    private final MessageSource messageSource;
    private final AuditService auditService;

    private static final String RETIRED_MESSAGE =
            "Database RBAC mutations are retired: roles and permissions are authoritative from platform Role.java "
                    + "(read-only). Update Role.java and redeploy to change effective permissions.";

    private static final List<String> CANONICAL_PERMISSION_CODES = canonicalPermissionCodes();
    private static final Map<String, Long> PERMISSION_ID_BY_CODE = buildPermissionIdMap();

    private String message(String code) {
        return messageSource.getMessage(code, null, LocaleContextHolder.getLocale());
    }

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(size, 1);
        int from = safePage * safeSize;
        int to = Math.min(from + safeSize, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), safePage, safeSize, (long) to < list.size());
    }

    private static List<String> canonicalPermissionCodes() {
        TreeSet<String> codes = new TreeSet<>(Comparator.naturalOrder());
        for (Role role : Role.values()) {
            for (String permission : role.getDefaultPermissions()) {
                if (!"*".equals(permission)) {
                    codes.add(permission);
                }
            }
        }
        return List.copyOf(codes);
    }

    private static Map<String, Long> buildPermissionIdMap() {
        Map<String, Long> ids = new LinkedHashMap<>();
        long id = 1L;
        for (String code : CANONICAL_PERMISSION_CODES) {
            ids.put(code, id++);
        }
        return Map.copyOf(ids);
    }

    /* ─── Roles (authoritative read-only) ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/roles")
    public Result<PageResult<RoleResp>> listRoles(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<RoleResp> list = Arrays.stream(Role.values()).map(this::toResp).toList();
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @com.deepcommerce.platform.security.permission.RequireStepUp
    @PostMapping("/roles")
    public Result<RoleResp> createRole(@RequestBody RoleReq req) {
        throw retired("CREATE_ROLE", req != null ? req.roleCode() : null);
    }

    @RequirePermission("sc:role:edit")
    @PutMapping("/roles/{id}")
    public Result<RoleResp> updateRole(@PathVariable Long id, @RequestBody RoleReq req) {
        throw retired("UPDATE_ROLE", String.valueOf(id));
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/roles/{id}")
    public Result<Void> deleteRole(@PathVariable Long id) {
        throw retired("DELETE_ROLE", String.valueOf(id));
    }

    /* ─── Permissions (authoritative read-only) ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/permissions/effective")
    public Result<Map<String, Object>> effectivePermissions() {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        List<String> roleKeys = ctx.getRoles() == null ? List.of()
                : ctx.getRoles().stream().sorted().toList();
        TreeSet<String> effective = new TreeSet<>(Comparator.naturalOrder());
        for (String roleKey : roleKeys) {
            Role role = Role.fromKey(roleKey);
            if (role == null) continue;
            if (role.getDefaultPermissions().contains("*")) {
                effective.addAll(CANONICAL_PERMISSION_CODES);
                effective.add("sc:role:edit");
                effective.add("oc:inventory:handle");
            } else {
                effective.addAll(role.getDefaultPermissions());
            }
        }
        List<Map<String, Object>> stepUpPermissions = effective.stream()
                .filter(PermissionCatalog::requiresStepUpKey)
                .map(code -> Map.<String, Object>of(
                        "permCode", code,
                        "risk", PermissionCatalog.riskOf(code),
                        "stepUpRequired", true))
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", ctx.getUserId());
        body.put("username", ctx.getUsername());
        body.put("roles", roleKeys);
        body.put("effectivePermissions", List.copyOf(effective));
        body.put("workspaceId", ctx.getWorkspaceId());
        body.put("workspaceType", ctx.getWorkspaceType());
        body.put("tenantId", ctx.getTenantId());
        body.put("maisonId", ctx.getMaisonId());
        body.put("storeScope", ctx.getStoreScope() == null ? List.of() : ctx.getStoreScope().stream().sorted().toList());
        body.put("channelScope", ctx.getChannelScope() == null ? List.of() : ctx.getChannelScope().stream().sorted().toList());
        body.put("brandScope", ctx.getBrandScope() == null ? List.of() : ctx.getBrandScope().stream().sorted().toList());
        body.put("sellingEntityScope", ctx.getSellingEntityScope() == null ? List.of() : ctx.getSellingEntityScope().stream().sorted().toList());
        body.put("regionScope", ctx.getRegionScope() == null ? List.of() : ctx.getRegionScope().stream().sorted().toList());
        body.put("fieldScope", ctx.getFieldScope() == null ? List.of() : ctx.getFieldScope().stream().sorted().toList());
        body.put("mfaAuthenticated", ctx.isMfaAuthenticated());
        body.put("stepUpPermissions", stepUpPermissions);
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:view")
    @GetMapping("/permissions")
    public Result<PageResult<PermResp>> listPermissions(
            @RequestParam(required = false) String module,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "200") int size) {
        List<PermResp> list = CANONICAL_PERMISSION_CODES.stream()
                .filter(code -> module == null || module.isBlank()
                        || moduleOf(code).equalsIgnoreCase(module.trim())
                        || code.toLowerCase(Locale.ROOT).startsWith(module.trim().toLowerCase(Locale.ROOT) + ":"))
                .map(this::toResp)
                .toList();
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/permissions")
    public Result<PermResp> createPermission(@RequestBody PermReq req) {
        throw retired("CREATE_PERMISSION", req != null ? req.permCode() : null);
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/permissions/{id}")
    public Result<Void> deletePermission(@PathVariable Long id) {
        throw retired("DELETE_PERMISSION", String.valueOf(id));
    }

    /* ─── Role-Permission bindings (authoritative read-only) ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/roles/{roleId}/permissions")
    public Result<PageResult<Long>> listRolePermissionIds(@PathVariable Long roleId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "200") int size) {
        Role role = resolveRole(roleId);
        List<Long> ids = rolePermissionIds(role);
        return Result.ok(paginate(ids, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/roles/{roleId}/permissions")
    public Result<Void> assignPermission(@PathVariable Long roleId, @RequestBody AssignReq req) {
        throw retired("ASSIGN_PERMISSION", roleId + "-" + (req != null ? req.permissionId() : null));
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/roles/{roleId}/permissions/{permissionId}")
    public Result<Void> revokePermission(@PathVariable Long roleId, @PathVariable Long permissionId) {
        throw retired("REVOKE_PERMISSION", roleId + "-" + permissionId);
    }

    /* ─── Helpers ─── */

    private ResponseStatusException retired(String operation, String target) {
        String operator = UserContext.get() != null && UserContext.get().getUsername() != null
                ? UserContext.get().getUsername()
                : UserContext.get() != null ? UserContext.get().getUserId() : "anonymous";
        try {
            auditService.recordAction("RBAC", target != null ? target : operation,
                    "MUTATION_REJECTED", operator, "REJECTED", null, operation);
        } catch (Exception e) {
            log.warn("Failed to audit rejected RBAC mutation: {}", e.getMessage());
        }
        log.warn("Rejected retired RBAC mutation {} by {}", operation, operator);
        return new ResponseStatusException(HttpStatus.GONE, RETIRED_MESSAGE);
    }

    private Role resolveRole(Long roleId) {
        if (roleId == null || roleId < 1 || roleId > Role.values().length) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, message("error.role.notFound"));
        }
        return Role.values()[roleId.intValue() - 1];
    }

    private RoleResp toResp(Role role) {
        List<String> permissions = expandedPermissions(role);
        return new RoleResp((long) role.ordinal() + 1, role.getKey(), role.getDisplayName(),
                "Canonical role defined in platform Role.java (read-only)", permissions);
    }

    private List<String> expandedPermissions(Role role) {
        if (role.getDefaultPermissions().contains("*")) {
            return CANONICAL_PERMISSION_CODES;
        }
        return role.getDefaultPermissions().stream().sorted().toList();
    }

    private List<Long> rolePermissionIds(Role role) {
        List<Long> ids = new ArrayList<>();
        for (String code : expandedPermissions(role)) {
            Long id = PERMISSION_ID_BY_CODE.get(code);
            if (id != null) {
                ids.add(id);
            }
        }
        ids.sort(Comparator.naturalOrder());
        return ids;
    }

    private PermResp toResp(String permCode) {
        long id = PERMISSION_ID_BY_CODE.getOrDefault(permCode, 0L);
        String module = moduleOf(permCode);
        String name = displayNameOf(permCode);
        return new PermResp(id, permCode, name, module, "Canonical permission from platform Role.java",
                PermissionCatalog.riskOf(permCode), PermissionCatalog.requiresStepUpKey(permCode));
    }

    private String moduleOf(String permCode) {
        int idx = permCode.lastIndexOf(':');
        return idx > 0 ? permCode.substring(0, idx) : "general";
    }

    private String displayNameOf(String permCode) {
        int idx = permCode.lastIndexOf(':');
        String action = idx >= 0 ? permCode.substring(idx + 1) : permCode;
        if (action.isEmpty()) {
            return permCode;
        }
        String human = action.substring(0, 1).toUpperCase(Locale.ROOT) + action.substring(1);
        return human + " (" + moduleOf(permCode) + ")";
    }

    /* ─── DTOs ─── */

    public record RoleReq(String roleCode, String roleName, String description) {}
    public record RoleResp(Long id, String roleCode, String roleName, String description, List<String> permissions) {}
    public record PermReq(String permCode, String permName, String module, String description) {}
    public record PermResp(Long id, String permCode, String permName, String module, String description,
                           String risk, boolean stepUpRequired) {}
    public record AssignReq(Long permissionId) {}
}
