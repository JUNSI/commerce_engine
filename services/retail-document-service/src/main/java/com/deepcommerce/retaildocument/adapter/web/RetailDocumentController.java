package com.deepcommerce.retaildocument.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.retaildocument.application.service.RetailDocumentService;
import com.deepcommerce.retaildocument.domain.entity.RetailDocument;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/retail-documents")
@RequiredArgsConstructor
public class RetailDocumentController {
    private final RetailDocumentService service;

    @GetMapping("/{id}")
    public Result<RetailDocument> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{documentNo}")
    public Result<RetailDocument> getByNo(@PathVariable String documentNo) {
        return Result.ok(service.findByDocumentNo(documentNo), TraceContext.getOrCreate());
    }

    @GetMapping("/order/{orderNo}")
    public Result<List<RetailDocument>> listByOrder(@PathVariable String orderNo) {
        return Result.ok(service.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}")
    public Result<Page<RetailDocument>> listByCustomer(@PathVariable String customerId, Pageable pageable) {
        return Result.ok(service.listByCustomer(customerId, pageable), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<RetailDocument> create(@RequestBody RetailDocument document) {
        return Result.ok(service.create(document), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<RetailDocument> update(@PathVariable Long id, @RequestBody RetailDocument update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/print")
    public Result<RetailDocument> recordPrint(@PathVariable Long id) {
        return Result.ok(service.recordPrint(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/email")
    public Result<RetailDocument> recordEmail(@PathVariable Long id) {
        return Result.ok(service.recordEmail(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/void")
    public Result<RetailDocument> voidDocument(@PathVariable Long id, @RequestParam String reason) {
        return Result.ok(service.voidDocument(id, reason), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }
}
