package com.deepcommerce.address.adapter.web;

import com.deepcommerce.address.application.service.AddressService;
import com.deepcommerce.address.domain.entity.Address;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/addresss")
@RequiredArgsConstructor
public class AddressController {
    private final AddressService service;

    @GetMapping("/{id}")
    public Result<Address> get(@PathVariable Long id) {
        return Result.ok(service.findById(id), TraceContext.getOrCreate());
    }

    @GetMapping("/no/{addressNo}")
    public Result<Address> getByNo(@PathVariable String addressNo) {
        return Result.ok(service.findByAddressNo(addressNo), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}")
    public Result<List<Address>> listByCustomer(@PathVariable String customerId,
                                                 @RequestParam(required = false) String type) {
        return Result.ok(service.findByCustomer(customerId, type), TraceContext.getOrCreate());
    }

    @GetMapping("/customer/{customerId}/default")
    public Result<Address> getDefault(@PathVariable String customerId,
                                       @RequestParam(required = false) String type) {
        return Result.ok(service.findDefaultAddress(customerId, type), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<Address> create(@RequestBody Address address) {
        return Result.ok(service.create(address), TraceContext.getOrCreate());
    }

    @PutMapping("/{id}")
    public Result<Address> update(@PathVariable Long id, @RequestBody Address update) {
        return Result.ok(service.update(id, update), TraceContext.getOrCreate());
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/default")
    public Result<Address> setDefault(@PathVariable Long id) {
        return Result.ok(service.setDefault(id), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/verify")
    public Result<Address> verify(@PathVariable Long id, @RequestParam String source) {
        return Result.ok(service.verifyAddress(id, source), TraceContext.getOrCreate());
    }
}
