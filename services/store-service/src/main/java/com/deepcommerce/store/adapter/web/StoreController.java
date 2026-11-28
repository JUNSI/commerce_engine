package com.deepcommerce.store.adapter.web;

import com.deepcommerce.store.application.service.StoreService;
import com.deepcommerce.store.domain.entity.Store;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/stores")
@RequiredArgsConstructor
public class StoreController {
    private final StoreService service;

    @GetMapping
    public Result<Page<Store>> list(Pageable pageable) {
        return Result.ok(service.list(pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/{id}")
    public Result<Store> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/by-country")
    public Result<List<Store>> byCountry(@RequestParam String country) {
        return Result.ok(service.findByCountry(country), TraceContext.getOrCreate());
    }

    @GetMapping("/by-status")
    public Result<List<Store>> byStatus(@RequestParam String status) {
        return Result.ok(service.findByStatus(status), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Store> create(@RequestBody Store store) {
        return Result.ok(service.create(store), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Store> update(@PathVariable Long id, @RequestBody Store store) {
        return Result.ok(service.update(id, store), TraceContext.getOrCreate());
    }
}
