package com.deepcommerce.care.adapter.web;

import com.deepcommerce.care.application.service.CareTicketService;
import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/care-tickets")
@RequiredArgsConstructor
public class CareTicketController {
    private final CareTicketService service;

    @GetMapping
    public Result<PageResult<CareTicket>> list(Pageable pageable) {
        return Result.ok(PageResult.of(service.list(pageable)), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<CareTicket> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/by-status")
    public Result<List<CareTicket>> byStatus(@RequestParam String status) {
        return Result.ok(service.findByStatus(status), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<CareTicket> create(@RequestBody CareTicket ticket) {
        return Result.ok(service.create(ticket), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<CareTicket> update(@PathVariable Long id, @RequestBody CareTicket ticket) {
        return Result.ok(service.update(id, ticket), TraceContext.getOrCreate());
    }
}
