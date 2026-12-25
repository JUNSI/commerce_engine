package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.DlqAdminService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/dlq")
@RequiredArgsConstructor
public class DlqAdminController {

    private final DlqAdminService service;

    @Value("${ce.admin.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    @RequirePermission("ic:dlq:view")
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(required = false) String status) {
        return Result.ok(service.list(page, size, status), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:retry")
    @RequireStepUp
    @PostMapping("/{id}/replay")
    public Result<Map<String, Object>> replay(@PathVariable Long id) {
        return Result.ok(service.replay(id), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:retry")
    @RequireStepUp
    @PostMapping("/{id}/skip")
    public Result<Map<String, Object>> skip(@PathVariable Long id,
                                            @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.skip(id, text(body, "reason")), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:dlq:retry")
    @RequireStepUp
    @PostMapping("/{id}/manual")
    public Result<Map<String, Object>> manual(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.markManual(id, text(body, "reason")), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
