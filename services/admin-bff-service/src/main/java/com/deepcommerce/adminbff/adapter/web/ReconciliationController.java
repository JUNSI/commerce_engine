package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.ScopedReconciliation;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Map;

import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

@RestController
@RequestMapping("/admin/api/v1")
public class ReconciliationController {
    private final Optional<ScopedReconciliation> reader;

    public ReconciliationController(Optional<ScopedReconciliation> reader) { this.reader = reader; }

    @GetMapping("/reconciliation-records")
    @RequirePermission("ic:rec:handle")
    public Result<PageResult<ScopedReconciliation.Row>> list(HttpServletResponse response,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status) {
        response.setHeader("Cache-Control", "no-store");
        try {
            var store = reader.orElseThrow(() -> new ResponseStatusException(SERVICE_UNAVAILABLE));
            return Result.ok(store.list(status, page, size), TraceContext.getOrCreate());
        } catch (DataAccessException | TransactionException unavailable) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        }
    }

    @GetMapping("/av/reconciliation")
    @RequirePermission("ic:rec:handle")
    public Result<PageResult<Map<String, Object>>> overview(HttpServletResponse response,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        var records = list(response, page, size, null).getData();
        var rows = records.getData().stream().map(row -> {
            String display = switch (row.matchState()) {
                case "MATCHED" -> "matched";
                case "DISCREPANCY" -> "mismatch";
                case "MISSING" -> "missing";
                case "PENDING" -> "pending";
                default -> throw new ResponseStatusException(SERVICE_UNAVAILABLE);
            };
            return Map.<String, Object>of("id", row.reconciliationNo(), "source", row.adapterVendor(),
                    "target", row.channel(), "status", display, "recordStatus", row.status(),
                    "diffCount", new java.math.BigDecimal(row.diffAmount()).signum() == 0 ? 0 : 1,
                    "lastRun", row.observedAt());
        }).toList();
        return Result.ok(new PageResult<>(rows, records.getTotal(), page, size, records.getHasNext()), TraceContext.getOrCreate());
    }

    /** No legacy numeric ID can authorize a command. Await the scoped Admin Domain command contract. */
    @RequirePermission("ic:rec:handle")
    @PostMapping({"/reconciliation-records/{id}/confirm", "/reconciliation-records/{id}/adjust", "/reconciliation-records/{id}/close"})
    public void unavailable() { throw new ResponseStatusException(SERVICE_UNAVAILABLE); }
}
