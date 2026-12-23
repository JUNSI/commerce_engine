package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
}
