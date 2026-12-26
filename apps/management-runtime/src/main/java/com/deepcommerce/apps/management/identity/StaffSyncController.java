package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * R2.3 MyAccess staff sync endpoint embedded in the management runtime.
 * Permission key reuses the canonical management role matrix (Role enum).
 */
@RestController
@RequestMapping("/api/v1/identity")
@RequiredArgsConstructor
public class StaffSyncController {

    private final StaffSyncService staffSyncService;

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @org.springframework.web.bind.annotation.GetMapping("/myaccess/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(staffSyncService.status(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/staff-sync")
    public Result<Map<String, Object>> staffSync(@RequestBody StaffSyncService.StaffSyncRequest request) {
        return Result.ok(staffSyncService.sync(request), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/myaccess/reconcile")
    public Result<Map<String, Object>> reconcile(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(staffSyncService.reconcile(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/myaccess/webhook")
    public Result<Map<String, Object>> myAccessWebhook(
            @RequestBody String rawBody,
            @RequestHeader(value = "X-MyAccess-Signature", required = false) String signature,
            @RequestHeader(value = "X-MyAccess-Timestamp", required = false) String timestamp) {
        return Result.ok(staffSyncService.handleWebhook(rawBody, signature, timestamp), TraceContext.getOrCreate());
    }
}
