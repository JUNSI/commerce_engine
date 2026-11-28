package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.domain.permission.*;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class PermissionController {

    private final MessageSource messageSource;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final AuditService auditService;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }

    /* ─── Roles ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/roles")
    public Result<PageResult<RoleResp>> listRoles(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<RoleResp> list = roleRepository.findAll().stream().map(this::toResp).toList();
        return Result.ok(paginate(list, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/roles")
    public Result<RoleResp> createRole(@RequestBody RoleReq req) {
        Role entity = new Role();
        entity.setRoleCode(req.roleCode());
        entity.setRoleName(req.roleName());
        entity.setDescription(req.description());
        Role saved = roleRepository.save(entity);
        auditService.recordAction("ROLE", String.valueOf(saved.getId()), "CREATE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PutMapping("/roles/{id}")
    public Result<RoleResp> updateRole(@PathVariable Long id, @RequestBody RoleReq req) {
        Role entity = roleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.role.notFound")));
        entity.setRoleCode(req.roleCode());
        entity.setRoleName(req.roleName());
        entity.setDescription(req.description());
        Role saved = roleRepository.save(entity);
        auditService.recordAction("ROLE", String.valueOf(saved.getId()), "UPDATE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/roles/{id}")
    public Result<Void> deleteRole(@PathVariable Long id) {
        rolePermissionRepository.deleteByRoleId(id);
        roleRepository.deleteById(id);
        auditService.recordAction("ROLE", String.valueOf(id), "DELETE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    /* ─── Permissions ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/permissions")
    public Result<PageResult<PermResp>> listPermissions(
            @RequestParam(required = false) String module,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Permission> list = module != null && !module.isEmpty()
                ? permissionRepository.findByModule(module)
                : permissionRepository.findAll();
        return Result.ok(paginate(list.stream().map(this::toResp).toList(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/permissions")
    public Result<PermResp> createPermission(@RequestBody PermReq req) {
        Permission entity = new Permission();
        entity.setPermCode(req.permCode());
        entity.setPermName(req.permName());
        entity.setModule(req.module());
        entity.setDescription(req.description());
        Permission saved = permissionRepository.save(entity);
        auditService.recordAction("PERMISSION", String.valueOf(saved.getId()), "CREATE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(toResp(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/permissions/{id}")
    public Result<Void> deletePermission(@PathVariable Long id) {
        permissionRepository.deleteById(id);
        auditService.recordAction("PERMISSION", String.valueOf(id), "DELETE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    /* ─── Role-Permission bindings ─── */

    @RequirePermission("sc:role:view")
    @GetMapping("/roles/{roleId}/permissions")
    public Result<PageResult<Long>> listRolePermissionIds(@PathVariable Long roleId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<Long> ids = rolePermissionRepository.findByRoleId(roleId).stream()
                .map(RolePermission::getPermissionId).toList();
        return Result.ok(paginate(ids, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @PostMapping("/roles/{roleId}/permissions")
    public Result<Void> assignPermission(@PathVariable Long roleId, @RequestBody AssignReq req) {
        boolean exists = rolePermissionRepository.findByRoleId(roleId).stream()
                .anyMatch(rp -> rp.getPermissionId().equals(req.permissionId()));
        if (!exists) {
            RolePermission rp = new RolePermission();
            rp.setRoleId(roleId);
            rp.setPermissionId(req.permissionId());
            rolePermissionRepository.save(rp);
        }
        auditService.recordAction("ROLE_PERMISSION", roleId + "-" + req.permissionId(), "ASSIGN", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @DeleteMapping("/roles/{roleId}/permissions/{permissionId}")
    public Result<Void> revokePermission(@PathVariable Long roleId, @PathVariable Long permissionId) {
        rolePermissionRepository.deleteByRoleIdAndPermissionId(roleId, permissionId);
        auditService.recordAction("ROLE_PERMISSION", roleId + "-" + permissionId, "REVOKE", UserContext.get() != null ? UserContext.get().getUserId() : "system", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    /* ─── DTOs ─── */

    private RoleResp toResp(Role e) {
        List<String> perms = rolePermissionRepository.findByRoleId(e.getId()).stream()
                .map(RolePermission::getPermissionId)
                .map(pid -> permissionRepository.findById(pid).map(Permission::getPermCode).orElse(""))
                .filter(p -> !p.isEmpty())
                .toList();
        return new RoleResp(e.getId(), e.getRoleCode(), e.getRoleName(), e.getDescription(), perms);
    }

    private PermResp toResp(Permission e) {
        return new PermResp(e.getId(), e.getPermCode(), e.getPermName(), e.getModule(), e.getDescription());
    }

    public record RoleReq(String roleCode, String roleName, String description) {}
    public record RoleResp(Long id, String roleCode, String roleName, String description, List<String> permissions) {}
    public record PermReq(String permCode, String permName, String module, String description) {}
    public record PermResp(Long id, String permCode, String permName, String module, String description) {}
    public record AssignReq(Long permissionId) {}
}
