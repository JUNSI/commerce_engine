package com.deepcommerce.customer.adapter.web;

import com.deepcommerce.customer.application.dto.ProfileDto;
import com.deepcommerce.customer.application.service.CustomerService;
import com.deepcommerce.customer.domain.entity.Customer;
import com.deepcommerce.customer.domain.entity.CustomerAddress;
import com.deepcommerce.customer.domain.entity.SocialBinding;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CustomerController {
    private final CustomerService service;

    @PostMapping("/customers")
    public Result<Customer> create(@RequestBody CreateCustomerRequest request,
                                    @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        Customer customer = service.createCustomer(
                request.email(), request.mobile(), request.password(),
                request.name(), request.tier(), request.addresses(), request.consents());
        return Result.ok(customer, TraceContext.getOrCreate());
    }

    @PostMapping("/customers/light")
    public Result<Customer> createLight(@RequestBody LightCustomerRequest request) {
        Customer customer = service.createLightCustomer(
                request.email(), request.mobile(), request.consents());
        return Result.ok(customer, TraceContext.getOrCreate());
    }

    @GetMapping("/customers/{id}")
    public Result<Customer> get(@PathVariable Long id) {
        Customer customer = service.findById(id);
        return Result.ok(customer, TraceContext.getOrCreate());
    }

    @PostMapping("/customers/{id}")
    public Result<Customer> update(@PathVariable Long id,
                                    @RequestParam(name = "version", required = true) int version,
                                    @RequestBody Map<String, Object> request) {
        Customer customer = service.updateCustomer(id, version, request);
        return Result.ok(customer, TraceContext.getOrCreate());
    }

    @GetMapping("/customers/{id}/profile")
    public Result<ProfileDto> getProfile(@PathVariable Long id) {
        ProfileDto profile = service.getProfile(id);
        return Result.ok(profile, TraceContext.getOrCreate());
    }

    @GetMapping("/customers/{id}/addresses")
    public Result<List<CustomerAddress>> getAddresses(@PathVariable Long id) {
        List<CustomerAddress> addresses = service.getAddresses(id);
        return Result.ok(addresses, TraceContext.getOrCreate());
    }

    @GetMapping("/customers/search")
    public Result<List<Customer>> search(
            @RequestParam(name = "q") String q,
            @RequestParam(name = "limit", defaultValue = "10") int limit) {
        List<Customer> customers = service.searchCustomers(q, limit);
        return Result.ok(customers, TraceContext.getOrCreate());
    }

    @GetMapping("/customers")
    public Result<Page<Customer>> list(Pageable pageable) {
        return Result.ok(service.listCustomers(pageable), TraceContext.getOrCreate());
    }

    @PostMapping("/bindings")
    public Result<SocialBinding> createBinding(@RequestBody BindingRequest request) {
        SocialBinding binding = service.createBinding(request.customerId(), request.channel(), request.externalId());
        return Result.ok(binding, TraceContext.getOrCreate());
    }

    @DeleteMapping("/bindings/{id}")
    public Result<Void> deleteBinding(@PathVariable Long id) {
        service.deleteBinding(id);
        return Result.ok(TraceContext.getOrCreate());
    }

    public record CreateCustomerRequest(String email, String mobile, String password,
                                         String name, String tier, List<Map<String, Object>> addresses,
                                         List<Map<String, Object>> consents) {}
    public record LightCustomerRequest(String email, String mobile, List<Map<String, Object>> consents) {}
    public record BindingRequest(Long customerId, String channel, String externalId) {}
}
