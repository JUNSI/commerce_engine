package com.deepcommerce.delivery.adapter.web;

import com.deepcommerce.delivery.application.service.DeliveryMethodService;
import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/deliverys")
@RequiredArgsConstructor
public class DeliveryMethodController {
    private final DeliveryMethodService service;

    @GetMapping("/{id}")
    public Result<DeliveryMethod> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/code/{methodCode}")
    public Result<DeliveryMethod> getByCode(@PathVariable String methodCode) {
        return Result.ok(service.findByMethodCode(methodCode), TraceContext.getOrCreate());
    }

    @GetMapping("/country/{countryCode}")
    public Result<List<DeliveryMethod>> listByCountry(@PathVariable String countryCode) {
        return Result.ok(service.findActiveByCountry(countryCode), TraceContext.getOrCreate());
    }

    @GetMapping("/express")
    public Result<List<DeliveryMethod>> listExpress() {
        return Result.ok(service.findExpressMethods(), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<Page<DeliveryMethod>> list(Pageable pageable) {
        return Result.ok(service.list(pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/type/{type}")
    public Result<Page<DeliveryMethod>> listByType(@PathVariable String type, Pageable pageable) {
        return Result.ok(service.listByType(type, pageable), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<DeliveryMethod> create(@RequestBody DeliveryMethod method) {
        return Result.ok(service.create(method), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<DeliveryMethod> update(@PathVariable Long id, @RequestBody DeliveryMethod update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/fee")
    public Result<BigDecimal> calculateFee(@PathVariable Long id,
                                            @RequestParam BigDecimal orderAmount,
                                            @RequestParam(required = false) BigDecimal weightKg) {
        return Result.ok(service.calculateShippingFee(id, orderAmount, weightKg), TraceContext.getOrCreate());
    }
}
