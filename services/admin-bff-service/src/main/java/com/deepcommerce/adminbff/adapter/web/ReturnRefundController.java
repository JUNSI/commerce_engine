package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.ReturnRequest;
import com.deepcommerce.adminbff.domain.adapter.ReturnRequestRepository;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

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

    @GetMapping("/{returnNo}")
    public Result<ReturnRequest> get(@PathVariable String returnNo) {
        return repository.findByReturnNo(returnNo)
                .map(r -> Result.ok(r, TraceContext.getOrCreate()))
                .orElseGet(() -> Result.ok(null, TraceContext.getOrCreate()));
    }

    @GetMapping("/order/{orderNo}")
    public Result<List<ReturnRequest>> getByOrder(@PathVariable String orderNo) {
        return Result.ok(repository.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @PostMapping
    public Result<ReturnRequest> create(@RequestBody Map<String, Object> request) {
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

    @PostMapping("/{id}/approve")
    public Result<ReturnRequest> approve(@PathVariable Long id) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("APPROVED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/schedule-pickup")
    public Result<ReturnRequest> schedulePickup(@PathVariable Long id, @RequestBody Map<String, String> request) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("PICKUP_SCHEDULED");
        r.setPickupTrackingNo(request.get("trackingNo"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/receive")
    public Result<ReturnRequest> receive(@PathVariable Long id) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("RECEIVED");
        r.setWarehouseReceiptAt(LocalDateTime.now());
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/inspect")
    public Result<ReturnRequest> inspect(@PathVariable Long id, @RequestBody Map<String, String> request) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("INSPECTED");
        r.setInspectionResult(request.get("result"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/refund")
    public Result<ReturnRequest> refund(@PathVariable Long id) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setRefundStatus("SUCCESS");
        r.setStatus("REFUNDED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/close")
    public Result<ReturnRequest> close(@PathVariable Long id) {
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("CLOSED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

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