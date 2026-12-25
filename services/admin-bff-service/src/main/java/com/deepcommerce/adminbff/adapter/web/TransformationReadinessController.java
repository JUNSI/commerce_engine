package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.TransformationReadinessService;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/platform")
@RequiredArgsConstructor
public class TransformationReadinessController {

    private final TransformationReadinessService readinessService;

    @RequirePermission("dc:infra:view|ic:adapter:view|sc:config:view")
    @GetMapping("/transformation-readiness")
    public Result<Map<String, Object>> readiness() {
        return Result.ok(readinessService.readiness(), TraceContext.getOrCreate());
    }
}
