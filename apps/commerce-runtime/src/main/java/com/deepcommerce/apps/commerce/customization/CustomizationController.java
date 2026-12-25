package com.deepcommerce.apps.commerce.customization;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("commerce-api")
@RequestMapping("/api/v1/customization")
@RequiredArgsConstructor
public class CustomizationController {

    private final CustomizationService customizationService;

    @RequirePermission("oc:order:view|oc:order:handle")
    @GetMapping("/options")
    public Result<java.util.Map<String, Object>> options(@RequestParam("sku") String sku) {
        return Result.ok(customizationService.externalOptions(sku), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/validate")
    public Result<java.util.Map<String, Object>> validate(@RequestBody(required = false) java.util.Map<String, Object> body) {
        return Result.ok(customizationService.validateSelection(body), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/confirm")
    public Result<java.util.Map<String, Object>> confirm(@RequestBody(required = false) java.util.Map<String, Object> body) {
        return Result.ok(customizationService.confirmSelection(body), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view|oc:order:handle")
    @GetMapping("/requests/{requestNo}")
    public Result<java.util.Map<String, Object>> request(@PathVariable String requestNo) {
        return Result.ok(customizationService.getRequest(requestNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/requests/{requestNo}/compensate")
    public Result<java.util.Map<String, Object>> compensate(@PathVariable String requestNo,
                                                          @RequestBody(required = false) java.util.Map<String, Object> body) {
        return Result.ok(customizationService.compensate(requestNo, body), TraceContext.getOrCreate());
    }
}
