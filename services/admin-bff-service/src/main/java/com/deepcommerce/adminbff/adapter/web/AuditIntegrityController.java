package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/audit-logs/integrity")
@RequiredArgsConstructor
public class AuditIntegrityController {

    private final AuditService auditService;

    @RequirePermission("sc:audit:view|sc:audit:export")
    @GetMapping("/verify")
    public Result<Map<String, Object>> verify() {
        return Result.ok(auditService.verifyChain(), TraceContext.getOrCreate());
    }
}
