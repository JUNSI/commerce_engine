package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.application.ScopedCallMetrics;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Expose only scoped diagnostic receipt reads, without importing the legacy adapter proxy. */
@RestController
@RequestMapping("/admin/api/v1")
@Profile("management-api & !management-worker")
@ConditionalOnProperty(name = {"ce.management.operator-assignments.workspaces.enabled",
        "ce.management.evidence-api.enabled", "ce.management.call-metrics.enabled"}, havingValue = "true")
@Import(ScopedCallMetrics.class)
class ManagementCallMetricsController {
    private final ScopedCallMetrics metrics;

    ManagementCallMetricsController(ScopedCallMetrics metrics) {
        this.metrics = metrics;
    }

    @GetMapping({"/call-logs", "/call-logs/{vendor}"})
    @RequirePermission("ic:mon:view")
    public Result<PageResult<Map<String, Object>>> logs(@PathVariable(required = false) String vendor,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return Result.ok(metrics.logs(vendor, page, size), TraceContext.getOrCreate());
    }

    @GetMapping("/av/logs")
    @RequirePermission("ic:mon:view")
    public Result<PageResult<Map<String, Object>>> activity(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return Result.ok(metrics.activity(page, size), TraceContext.getOrCreate());
    }

    @GetMapping("/adapters/aggregate/metrics")
    @RequirePermission("ic:mon:view")
    public Result<Map<String, Object>> aggregate() {
        return Result.ok(metrics.aggregate(), TraceContext.getOrCreate());
    }

    @GetMapping("/adapters/{vendor}/metrics")
    @RequirePermission("ic:adp:view")
    public Result<PageResult<Map<String, Object>>> windows(@PathVariable String vendor,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return Result.ok(metrics.windows(vendor, page, size), TraceContext.getOrCreate());
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public void unavailable() {
        // Do not expose SQL, parameters or downstream diagnostics.
    }
}
