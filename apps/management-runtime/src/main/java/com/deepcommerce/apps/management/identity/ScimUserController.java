package com.deepcommerce.apps.management.identity;

import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * SCIM 2.0-compatible Users endpoint backed by the local MyAccess staff/RBAC mapping.
 * Gated by ce.identity.myaccess.enabled and requires the canonical config-edit permission.
 */
@RestController
@RequestMapping("/scim/v2/Users")
@RequiredArgsConstructor
@RequirePermission("sc:config:edit")
public class ScimUserController {

    private final StaffSyncService staffSyncService;

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(name = "filter", required = false) String filter) {
        return ResponseEntity.ok(staffSyncService.scimList(filter));
    }

    @GetMapping("/{externalId}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String externalId) {
        return ResponseEntity.ok(staffSyncService.scimGet(externalId));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(staffSyncService.scimCreate(body));
    }

    @PatchMapping("/{externalId}")
    public ResponseEntity<Map<String, Object>> patch(@PathVariable String externalId,
                                                     @RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(staffSyncService.scimPatch(externalId, body));
    }

    @DeleteMapping("/{externalId}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable String externalId) {
        return ResponseEntity.ok(staffSyncService.scimDelete(externalId));
    }
}
