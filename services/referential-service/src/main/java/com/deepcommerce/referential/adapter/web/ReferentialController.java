package com.deepcommerce.referential.adapter.web;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.referential.application.service.ReferentialService;
import com.deepcommerce.referential.domain.entity.ReferentialEntry;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/referentials")
@RequiredArgsConstructor
public class ReferentialController {
    private final ReferentialService service;

    @GetMapping
    public Result<PageResult<ReferentialEntry>> list(Pageable pageable) {
        return Result.ok(PageResult.of(service.list(pageable)), TraceContext.getOrCreate());
    }

    @GetMapping("/by-category")
    public Result<List<ReferentialEntry>> byCategory(@RequestParam String category) {
        return Result.ok(service.findByCategory(category), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<ReferentialEntry> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<ReferentialEntry> create(@RequestBody ReferentialEntry entry) {
        return Result.ok(service.create(entry), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<ReferentialEntry> update(@PathVariable Long id, @RequestBody ReferentialEntry entry) {
        return Result.ok(service.update(id, entry), TraceContext.getOrCreate());
    }
}
