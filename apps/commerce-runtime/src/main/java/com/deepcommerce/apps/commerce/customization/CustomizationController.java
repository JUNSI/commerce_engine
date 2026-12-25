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
}
