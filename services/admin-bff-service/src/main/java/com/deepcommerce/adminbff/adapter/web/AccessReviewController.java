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
@RequestMapping("/admin/api/v1/access-reviews")
@RequiredArgsConstructor
public class AccessReviewController {

    private final PdpService service;

    @RequirePermission("sc:role:view|sc:role:edit")
    @GetMapping
    public Result<List<Map<String, Object>>> list() {
        return Result.ok(service.listCampaigns(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:view|sc:role:edit")
    @GetMapping("/{campaignNo}")
    public Result<Map<String, Object>> get(@PathVariable String campaignNo) {
        return Result.ok(service.getCampaign(campaignNo), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @RequireStepUp
    @PostMapping
    public Result<Map<String, Object>> create(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.createCampaign(body), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @RequireStepUp
    @PostMapping("/items/{itemId}/certify")
    public Result<Map<String, Object>> certify(@PathVariable Long itemId,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.certifyItem(itemId, text(body, "note")), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:role:edit")
    @RequireStepUp
    @PostMapping("/items/{itemId}/revoke")
    public Result<Map<String, Object>> revoke(@PathVariable Long itemId,
                                             @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.revokeItem(itemId, text(body, "note")), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
