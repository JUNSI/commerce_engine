package com.deepcommerce.apps.management.notification;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications/templates")
@RequiredArgsConstructor
public class NotificationTemplateController {

    private final NotificationTemplateService service;

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String templateCode) {
        return Result.ok(service.list(templateCode), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping
    public Result<Map<String, Object>> create(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.createDraft(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:approve")
    @PostMapping("/{id}/approve")
    public Result<Map<String, Object>> approve(@PathVariable Long id) {
        return Result.ok(service.approve(id), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:approve|sc:config:edit")
    @PostMapping("/{id}/activate")
    public Result<Map<String, Object>> activate(@PathVariable Long id) {
        return Result.ok(service.activate(id), TraceContext.getOrCreate());
    }
}
