package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.ReconciliationCenterService;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/reconciliation")
@RequiredArgsConstructor
public class ReconciliationCenterController {

    private final ReconciliationCenterService service;

    @RequirePermission("ic:rec:view")
    @GetMapping("/work-items")
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) String domain) {
        return Result.ok(service.list(page, size, status, domain), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:view")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(service.summary(), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/run/{domain}")
    public Result<Map<String, Object>> run(@PathVariable String domain,
                                           @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.run(domain, body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/work-items")
    public Result<Map<String, Object>> create(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.createManual(body), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/work-items/{id}/retry")
    public Result<Map<String, Object>> retry(@PathVariable Long id) {
        return Result.ok(service.retry(id), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/work-items/{id}/ignore")
    public Result<Map<String, Object>> ignore(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.ignore(id, text(body, "reason")), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/work-items/{id}/close")
    public Result<Map<String, Object>> close(@PathVariable Long id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(service.close(id, text(body, "reason")), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:view")
    @GetMapping("/work-items/export")
    public Result<Map<String, Object>> export(@RequestParam(required = false) String status,
                                              @RequestParam(required = false) String domain) {
        return Result.ok(service.exportCsv(status, domain), TraceContext.getOrCreate());
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String s = String.valueOf(body.get(key)).trim();
        return s.isEmpty() ? null : s;
    }
}
