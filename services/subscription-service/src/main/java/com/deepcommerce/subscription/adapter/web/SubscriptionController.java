package com.deepcommerce.subscription.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.subscription.application.service.SubscriptionService;
import com.deepcommerce.subscription.domain.entity.Subscription;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {
    private final SubscriptionService service;

    @GetMapping("/{id}")
    public Result<Subscription> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{subscriptionNo}")
    public Result<Subscription> getByNo(@PathVariable String subscriptionNo) {
        return Result.ok(service.findBySubscriptionNo(subscriptionNo), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}")
    public Result<Page<Subscription>> listByCustomer(@PathVariable String customerId, Pageable pageable) {
        return Result.ok(service.listByCustomer(customerId, pageable), TraceContext.getOrCreate());
    }

    @GetMapping("/due")
    public Result<List<Subscription>> findDueForBilling(@RequestParam LocalDateTime before) {
        return Result.ok(service.findDueForBilling(before), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Subscription> create(@RequestBody Subscription subscription) {
        return Result.ok(service.create(subscription), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Subscription> update(@PathVariable Long id, @RequestBody Subscription update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/cancel")
    public Result<Subscription> cancel(@PathVariable Long id, @RequestParam(required = false) String reason) {
        return Result.ok(service.cancel(id, reason), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/pause")
    public Result<Subscription> pause(@PathVariable Long id, @RequestParam LocalDateTime until) {
        return Result.ok(service.pause(id, until), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/resume")
    public Result<Subscription> resume(@PathVariable Long id) {
        return Result.ok(service.resume(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/renew")
    public Result<Subscription> renew(@PathVariable Long id) {
        return Result.ok(service.renew(id), TraceContext.getOrCreate());
    }
}
