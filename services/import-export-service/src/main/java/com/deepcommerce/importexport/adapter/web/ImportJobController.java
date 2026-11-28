package com.deepcommerce.importexport.adapter.web;

import com.deepcommerce.importexport.application.service.ImportJobService;
import com.deepcommerce.importexport.domain.entity.ImportJob;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/import-exports")
@RequiredArgsConstructor
public class ImportJobController {
    private final ImportJobService service;

    @GetMapping("/{id}")
    public Result<ImportJob> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{jobNo}")
    public Result<ImportJob> getByNo(@PathVariable String jobNo) {
        return Result.ok(service.findByJobNo(jobNo), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<ImportJob>> list(Pageable pageable) {
        return Result.ok(service.list(pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/type/{jobType}/entity/{entityType}")
    public Result<Page<ImportJob>> listByTypeAndEntity(@PathVariable String jobType,
                                                        @PathVariable String entityType,
                                                        Pageable pageable) {
        return Result.ok(service.listByTypeAndEntity(jobType, entityType, pageable), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<ImportJob> create(@RequestBody ImportJob job) {
        return Result.ok(service.create(job), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/start")
    public Result<ImportJob> start(@PathVariable Long id) {
        return Result.ok(service.start(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/complete")
    public Result<ImportJob> complete(@PathVariable Long id,
                                       @RequestParam int successRecords,
                                       @RequestParam int failedRecords,
                                       @RequestParam(required = false) String errorLog) {
        return Result.ok(service.complete(id, successRecords, failedRecords, errorLog), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/fail")
    public Result<ImportJob> fail(@PathVariable Long id, @RequestParam String errorLog) {
        return Result.ok(service.fail(id, errorLog), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }
}
