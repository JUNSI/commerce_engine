package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.ExceptionCenterService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/exceptions")
@RequiredArgsConstructor
public class ExceptionCenterController {

    private final ExceptionCenterService service;

    @RequirePermission("ic:dlq:view|ic:rec:view|ic:adapter:view|dc:dashboard:view|sc:approval:view")
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(required = false) String type,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(defaultValue = "false") boolean includeResolved) {
        return Result.ok(service.list(type, status, page, size, includeResolved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:view|ic:rec:view|ic:adapter:view|dc:dashboard:view|sc:approval:view")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(service.summary(), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:retry|ic:rec:handle|ic:adapter:config|sc:config:edit|sc:approval:handle|ic:adapter:operate")
    @PostMapping("/actions")
    public Result<Map<String, Object>> act(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.act(text(body, "type"), text(body, "id"), text(body, "action"),
            text(body, "reason")), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
