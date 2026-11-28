package com.deepcommerce.fapiao.adapter.web;

import com.deepcommerce.fapiao.application.service.FapiaoService;
import com.deepcommerce.fapiao.domain.entity.Fapiao;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fapiaos")
@RequiredArgsConstructor
public class FapiaoController {
    private final FapiaoService service;

    @GetMapping("/{id}")
    public Result<Fapiao> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{fapiaoNo}")
    public Result<Fapiao> getByNo(@PathVariable String fapiaoNo) {
        return Result.ok(service.findByFapiaoNo(fapiaoNo), TraceContext.getOrCreate());
    }

    @GetMapping("/order/{orderNo}")
    public Result<List<Fapiao>> listByOrder(@PathVariable String orderNo) {
        return Result.ok(service.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}")
    public Result<Page<Fapiao>> listByCustomer(@PathVariable String customerId, Pageable pageable) {
        return Result.ok(service.listByCustomer(customerId, pageable), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Fapiao> create(@RequestBody Fapiao fapiao) {
        return Result.ok(service.create(fapiao), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Fapiao> update(@PathVariable Long id, @RequestBody Fapiao update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/issue")
    public Result<Fapiao> issue(@PathVariable Long id,
                                 @RequestParam String externalSerialNo,
                                 @RequestParam String pdfUrl) {
        return Result.ok(service.issue(id, externalSerialNo, pdfUrl), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/fail")
    public Result<Fapiao> recordFailure(@PathVariable Long id, @RequestParam String errorMessage) {
        return Result.ok(service.recordFailure(id, errorMessage), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }
}
