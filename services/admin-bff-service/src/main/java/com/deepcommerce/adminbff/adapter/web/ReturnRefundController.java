package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.ReturnRequest;
import com.deepcommerce.adminbff.domain.adapter.ReturnRequestRepository;
import com.deepcommerce.adminbff.infrastructure.client.RmaRuntimeClient;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/api/v1/returns")
@RequiredArgsConstructor
public class ReturnRefundController {

    private final ReturnRequestRepository repository;

    @Autowired(required = false)
    private RmaRuntimeClient rmaRuntimeClient;

    @Value("${ce.admin.legacy-local-domain-writes.enabled:false}")
    private boolean legacyLocalDomainWritesEnabled;

    @Value("${ce.admin.runtime-rma.enabled:false}")
    private boolean runtimeRmaEnabled;

    private boolean runtimeEnabled() {
        return runtimeRmaEnabled && rmaRuntimeClient != null;
    }

    private void requireLegacyLocalDomainWriteEnabled(String action) {
        if (!legacyLocalDomainWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Legacy admin-bff local return write is retired (" + action + "); use the owning runtime API");
        }
    }

    private void requireRuntimeResult(Object result, String action) {
        if (result == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Commerce Runtime RMA API is unavailable; " + action + " was not performed");
        }
    }

    @RequirePermission("oc:care:view")
    @GetMapping
    public Result<PageResult<ReturnRequest>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) String search) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.list(page, size, status, orderNo, search);
            requireRuntimeResult(result, "list returns");
            List<ReturnRequest> rows = new ArrayList<>();
            if (result.get("data") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> map) rows.add(fromRuntimeMap(castMap(map)));
                }
            }
            long total = result.get("total") instanceof Number n ? n.longValue() : rows.size();
            boolean hasNext = result.get("hasNext") instanceof Boolean b ? b : (long) (page + 1) * size < total;
            return Result.ok(new PageResult<>(rows, (int) Math.min(total, Integer.MAX_VALUE), page, size, hasNext),
                TraceContext.getOrCreate());
        }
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
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.getByReturnNo(returnNo);
            if (result == null) return Result.ok(null, TraceContext.getOrCreate());
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        return repository.findByReturnNo(returnNo)
                .map(r -> Result.ok(r, TraceContext.getOrCreate()))
                .orElseGet(() -> Result.ok(null, TraceContext.getOrCreate()));
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/order/{orderNo}")
    public Result<List<ReturnRequest>> getByOrder(@PathVariable String orderNo) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.byOrder(orderNo);
            requireRuntimeResult(result, "list order returns");
            List<ReturnRequest> rows = new ArrayList<>();
            if (result.get("data") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> map) rows.add(fromRuntimeMap(castMap(map)));
                }
            }
            return Result.ok(rows, TraceContext.getOrCreate());
        }
        return Result.ok(repository.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping
    public Result<ReturnRequest> create(@RequestBody Map<String, Object> request) {
        if (runtimeEnabled()) {
            Map<String, Object> body = new LinkedHashMap<>();
            if (request != null) {
                for (String key : List.of("orderNo", "orderId", "customerId", "returnType", "reason",
                    "refundAmount", "currency", "idempotencyKey")) {
                    if (request.get(key) != null) body.put(key, request.get(key));
                }
            }
            Map<String, Object> result = rmaRuntimeClient.create(body);
            requireRuntimeResult(result, "create return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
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
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.approve(id);
            requireRuntimeResult(result, "approve return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        requireLegacyLocalDomainWriteEnabled("approve");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("APPROVED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/schedule-pickup")
    public Result<ReturnRequest> schedulePickup(@PathVariable Long id, @RequestBody Map<String, String> request) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.schedulePickup(id,
                request == null ? null : request.get("trackingNo"));
            requireRuntimeResult(result, "schedule pickup");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        requireLegacyLocalDomainWriteEnabled("schedulePickup");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("PICKUP_SCHEDULED");
        r.setPickupTrackingNo(request.get("trackingNo"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/receive")
    public Result<ReturnRequest> receive(@PathVariable Long id) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.receive(id);
            requireRuntimeResult(result, "receive return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        requireLegacyLocalDomainWriteEnabled("receive");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("RECEIVED");
        r.setWarehouseReceiptAt(LocalDateTime.now());
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/inspect")
    public Result<ReturnRequest> inspect(@PathVariable Long id, @RequestBody Map<String, String> request) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.inspect(id,
                request == null ? null : request.get("result"),
                request == null ? null : request.get("note"));
            requireRuntimeResult(result, "inspect return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        requireLegacyLocalDomainWriteEnabled("inspect");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("INSPECTED");
        r.setInspectionResult(request.get("result"));
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:refund|oc:care:handle")
    @RequireStepUp
    @PostMapping("/{id}/refund")
    public Result<ReturnRequest> refund(@PathVariable Long id) {
        return refundWithResult(id, null);
    }

    @RequirePermission("oc:payment:refund|oc:care:handle")
    @RequireStepUp
    @PostMapping("/{id}/refund-action")
    public Result<ReturnRequest> refundAction(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, String> request) {
        return refundWithResult(id, request == null ? null : request.get("simulateResult"));
    }

    private Result<ReturnRequest> refundWithResult(Long id, String simulateResult) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.refund(id, simulateResult);
            requireRuntimeResult(result, "refund return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        // M-phase (P0-23): real refund execution/confirmation belongs to the payment runtime.
        // Never flip local return/refund state to SUCCESS/REFUNDED without a payment-domain refund result.
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "Refund execution is deferred to the M phase (P0-23): local refund status cannot be marked SUCCESS; "
                        + "use the payment runtime refund workflow when available");
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/query-refund")
    public Result<ReturnRequest> queryRefund(@PathVariable Long id,
                                             @RequestBody(required = false) Map<String, String> request) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.queryRefund(id,
                request == null ? null : request.get("queryResult"));
            requireRuntimeResult(result, "query refund");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
            "Refund query is available only through the Commerce/Payment Runtime RMA workflow");
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/{id}/close")
    public Result<ReturnRequest> close(@PathVariable Long id) {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.close(id);
            requireRuntimeResult(result, "close return");
            return Result.ok(fromRuntimeMap(result), TraceContext.getOrCreate());
        }
        requireLegacyLocalDomainWriteEnabled("close");
        ReturnRequest r = repository.findById(id).orElseThrow();
        r.setStatus("CLOSED");
        return Result.ok(repository.save(r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/summary")
    public Result<Map<String, Long>> summary() {
        if (runtimeEnabled()) {
            Map<String, Object> result = rmaRuntimeClient.summary();
            requireRuntimeResult(result, "summarize returns");
            Map<String, Long> summary = new LinkedHashMap<>();
            for (String key : List.of("pending", "approved", "pickupScheduled", "received", "inspected",
                "refundPending", "refundFailed", "refunded", "rejected", "closed")) {
                Object value = result.get(key);
                summary.put(key, value instanceof Number n ? n.longValue() : 0L);
            }
            return Result.ok(summary, TraceContext.getOrCreate());
        }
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

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    private ReturnRequest fromRuntimeMap(Map<String, Object> map) {
        ReturnRequest r = new ReturnRequest();
        r.setId(asLong(map.get("id")));
        r.setReturnNo(str(map.get("returnNo")));
        r.setOrderNo(str(map.get("orderNo")));
        r.setOrderId(asLong(map.get("orderId")));
        r.setCustomerId(str(map.get("customerId")));
        r.setReturnType(str(map.get("returnType")));
        r.setStatus(str(map.get("status")));
        r.setReason(str(map.get("reason")));
        r.setPickupTrackingNo(str(map.get("pickupTrackingNo")));
        r.setWarehouseReceiptAt(asDateTime(map.get("warehouseReceiptAt")));
        r.setInspectionResult(str(map.get("inspectionResult")));
        Object refundAmount = map.get("refundAmount");
        if (refundAmount instanceof Number n) r.setRefundAmount(BigDecimal.valueOf(n.doubleValue()));
        else if (refundAmount != null) {
            try { r.setRefundAmount(new BigDecimal(String.valueOf(refundAmount))); } catch (Exception ignored) { }
        }
        r.setRefundStatus(str(map.get("refundStatus")));
        r.setRefundNo(str(map.get("refundNo")));
        r.setRefundFailureReason(str(map.get("refundFailureReason")));
        r.setCurrency(str(map.get("currency")));
        r.setCreatedAt(asDateTime(map.get("createdAt")));
        r.setUpdatedAt(asDateTime(map.get("updatedAt")));
        return r;
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Long asLong(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value != null) {
            try { return Long.parseLong(String.valueOf(value)); } catch (Exception ignored) { }
        }
        return null;
    }

    private static LocalDateTime asDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDateTime dt) return dt;
        try {
            return LocalDateTime.parse(String.valueOf(value));
        } catch (Exception ignored) {
            return null;
        }
    }
}
