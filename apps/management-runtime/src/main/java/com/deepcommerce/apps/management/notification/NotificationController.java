package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * R2.4 notification endpoints embedded in the management runtime.
 * Permission keys reuse the canonical management role matrix (Role enum).
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return Result.ok(notificationService.page(page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/send")
    public Result<Map<String, Object>> send(@RequestBody NotificationService.SendRequest request) {
        return Result.ok(notificationService.send(request), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/{notificationNo}/retry")
    public Result<Map<String, Object>> retry(@PathVariable String notificationNo) {
        return Result.ok(notificationService.retry(notificationNo), TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(notificationService.status(), TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view|sc:config:view")
    @GetMapping("/preferences")
    public Result<List<Map<String, Object>>> preferences() {
        return Result.ok(notificationService.preferences(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/preferences")
    public Result<Map<String, Object>> upsertPreference(@RequestBody Map<String, Object> body) {
        String channel = body == null || body.get("channel") == null ? null : String.valueOf(body.get("channel"));
        String recipient = body == null || body.get("recipient") == null ? null : String.valueOf(body.get("recipient"));
        Boolean optedIn = body != null && body.get("optedIn") instanceof Boolean b ? b
            : body != null && body.get("optedIn") != null
                ? Boolean.valueOf(String.valueOf(body.get("optedIn"))) : null;
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return Result.ok(notificationService.upsertPreference(channel, recipient, optedIn, reason), TraceContext.getOrCreate());
    }
}
