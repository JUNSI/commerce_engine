package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.ScopedOrderTrace;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.Optional;

import static org.springframework.http.HttpStatus.*;

/** Deliberately independent of the global AV dashboards. Never fall back to a Saga list. */
@RestController
public class OrderTraceController {
    private final Optional<ScopedOrderTrace> traces;

    public OrderTraceController(Optional<ScopedOrderTrace> traces) {
        this.traces = traces;
    }

    @GetMapping("/admin/api/v1/av/traces")
    @RequirePermission("oc:order:view")
    public Result<PageResult<ScopedOrderTrace.Entry>> traces(HttpServletRequest request, HttpServletResponse response,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        response.setHeader("Cache-Control", "no-store");
        var references = Collections.list(request.getHeaders("X-CE-Order-Reference"));
        if (references.size() != 1) throw new ResponseStatusException(BAD_REQUEST);
        var reader = traces.orElseThrow(() -> new ResponseStatusException(SERVICE_UNAVAILABLE));
        try {
            return Result.ok(reader.read(references.get(0), page, size), TraceContext.getOrCreate());
        } catch (DataAccessException | TransactionException unavailable) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        }
    }
}
