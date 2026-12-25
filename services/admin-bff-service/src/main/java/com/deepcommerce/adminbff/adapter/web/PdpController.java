package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.PdpService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/pdp")
@RequiredArgsConstructor
public class PdpController {

    private final PdpService service;

    @RequirePermission("sc:role:view|oc:order:view|dc:dashboard:view|ic:adapter:view")
    @PostMapping("/evaluate")
    public Result<Map<String, Object>> evaluate(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.evaluate(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:view|sc:role:edit")
    @GetMapping("/delegations")
    public Result<List<Map<String, Object>>> listDelegations() {
        return Result.ok(service.listDelegations(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:view|sc:role:edit")
    @RequireStepUp
    @PostMapping("/delegations")
    public Result<Map<String, Object>> createDelegation(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.createDelegation(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:view|sc:role:edit")
    @RequireStepUp
    @PostMapping("/delegations/{delegationNo}/revoke")
    public Result<Map<String, Object>> revokeDelegation(@PathVariable String delegationNo) {
        return Result.ok(service.revokeDelegation(delegationNo), TraceContext.getOrCreate());
    }
}
