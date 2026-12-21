package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.ReturnRequest;
import com.deepcommerce.adminbff.domain.adapter.ReturnRequestRepository;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/api/v1/returns")
@RequiredArgsConstructor
public class ReturnRefundController {

    private final ReturnRequestRepository repository;

    @Value("${ce.admin.legacy-local-domain-writes.enabled:false}")
    private boolean legacyLocalDomainWritesEnabled;

    private void requireLegacyLocalDomainWriteEnabled(String action) {
        if (!legacyLocalDomainWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Legacy admin-bff local return write is retired (" + action + "); use the owning runtime API");
        }
    }

    @RequirePermission("oc:care:view")
    @GetMapping
    public Result<PageResult<ReturnRequest>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status) {
        Page<ReturnRequest> result;
        if (status != null && !status.isEmpty()) {
            result = repository.findAll(
                    (root, query, cb) -> cb.equal(root.get("status"), status),
                    PageRequest.of(page, size, Sort.by("createdAt").descending()));
        } else {
            result = repository.findAll(PageRequest.of(page, size, Sort.by("createdAt").descending()));
        }
        return Result.ok(new PageResult<>(result.getContent(), (int) result.getTotalElements(), page, size, result.hasNext()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/{returnNo}")
    public Result<ReturnRequest> get(@PathVariable String returnNo) {
        return repository.findByReturnNo(returnNo)
                .map(r -> Result.ok(r, TraceContext.getOrCreate()))
                .orElseGet(() -> Result.ok(null, TraceContext.getOrCreate()));
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/order/{orderNo}")
    public Result<List<ReturnRequest>> getByOrder(@PathVariable String orderNo) {
        return Result.ok(repository.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping
    public Result<ReturnRequest> create(@RequestBody Map<String, Object> request) {
        requireLegacyLocalDomainWriteEnabled("create");
        ReturnRequest r = new ReturnRequest();
        r.setReturnNo("RET" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        r.setOrderNo((String) request.get("orderNo"));
        r.setOrderId(((Number) request.get("orderId")).longValue());
        r.setCustomerId((String) request.get("customerId"));
        r.setReturnType((String) request.get("returnType"));
        r.setReason((String) request.get("reason"));
        r.setRefundAmount(request.get("refundAmount") != null ? new BigDecimal(request.get("refundAmount").toString()) : null);
        r.setStatus("PENDING");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/approve")
    public Result<ReturnRequest> approve(@PathVariable Long id) {
        requireLegacyLocalDomainWriteEnabled("approve");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("APPROVED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/schedule-pickup")
    public Result<ReturnRequest> schedulePickup(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyLocalDomainWriteEnabled("schedulePickup");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("PICKUP_SCHEDULED");
        r.setPickupTrackingNo(request.get("trackingNo"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/receive")
    public Result<ReturnRequest> receive(@PathVariable Long id) {
        requireLegacyLocalDomainWriteEnabled("receive");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("RECEIVED");
        r.setWarehouseReceiptAt(LocalDateTime.now());
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/inspect")
    public Result<ReturnRequest> inspect(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyLocalDomainWriteEnabled("inspect");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("INSPECTED");
        r.setInspectionResult(request.get("result"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:refund")
    @PostMapping("/{id}/refund")
    public Result<ReturnRequest> refund(@PathVariable Long id) {
        // M-phase (P0-23): real refund execution/confirmation belongs to the payment runtime.
        // Never flip local return/refund state to SUCCESS/REFUNDED without a payment-domain refund result.
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Refund execution is deferred to the M phase (P0-23): local refund status cannot be marked SUCCESS; "
                        + "use the payment runtime refund workflow when available");
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/close")
    public Result<ReturnRequest> close(@PathVariable Long id) {
        requireLegacyLocalDomainWriteEnabled("close");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("CLOSED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/summary")
    public Result<Map<String, Long>> summary() {
        return Result.ok(Map.of(
                "pending", repository.countByStatus("PENDING"),
                "approved", repository.countByStatus("APPROVED"),
                "pickupScheduled", repository.countByStatus("PICKUP_SCHEDULED"),
                "received", repository.countByStatus("RECEIVED"),
                "inspected", repository.countByStatus("INSPECTED"),
                "refunded", repository.countByStatus("REFUNDED"),
                "closed", repository.countByStatus("CLOSED")
        ), TraceContext.getOrCreate());
    }
}