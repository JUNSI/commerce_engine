package com.deepcommerce.order.adapter.web;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.infrastructure.checkout.CheckoutOrderReference;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orderService;
    private final OrderCheckoutForwarder checkout;
    private final ObjectMapper mapper;

    @PostMapping
    public ResponseEntity<?> createOrder(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Channel") String channel,
            HttpServletRequest servlet) throws IOException {
        byte[] body = servlet.getInputStream().readNBytes(OrderCheckoutForwarder.MAX_BODY_BYTES + 1);
        if (checkout.enabled()) {
            var reply = checkout.create(authorization, idempotencyKey, channel, body);
            return ResponseEntity.status(reply.status()).cacheControl(CacheControl.noStore()).body(reply.body());
        }
        if (body.length > OrderCheckoutForwarder.MAX_BODY_BYTES) throw new IllegalArgumentException("Invalid request");
        var request = mapper.readValue(body, new TypeReference<Map<String, Object>>() {});
        Long customerId = Long.valueOf(request.get("customerId").toString());
        BigDecimal amount = new BigDecimal(request.get("amount").toString());
        String currency = (String) request.get("currency");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> itemMaps = (List<Map<String, Object>>) request.get("items");
        List<OrderItem> items = itemMaps == null ? null : itemMaps.stream().map(m -> {
            OrderItem i = new OrderItem();
            i.setSkuId((String) m.get("sku"));
            i.setSkuNameSnapshot((String) m.get("productName"));
            i.setQty((Integer) m.get("quantity"));
            i.setPriceSnapshot(new BigDecimal(m.get("unitPrice").toString()));
            i.setLineTotal(new BigDecimal(m.get("totalPrice").toString()));
            i.setCurrency((String) m.get("currency"));
            return i;
        }).toList();
        Order order = orderService.createOrder(customerId, amount, currency, channel, items);
        return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok(order, TraceContext.getOrCreate()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getOrder(@PathVariable String id,
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        if (checkout.enabled()) {
            final CheckoutOrderReference reference;
            try {
                reference = CheckoutOrderReference.http(id);
            } catch (IllegalArgumentException invalid) {
                var error = DcErrorCode.INVALID_REQUEST;
                return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                        .body(com.deepcommerce.common.web.dto.Result.error(error.getCode(), error.getMessage()));
            }
            var reply = checkout.read(authorization, reference);
            return ResponseEntity.status(reply.status()).cacheControl(CacheControl.noStore()).body(reply.body());
        }
        try {
            Order order = orderService.getOrder(Long.valueOf(id));
            return ResponseEntity.ok(Result.ok(order, TraceContext.getOrCreate()));
        } catch (DcException failure) {
            if (failure.getErrorCode() != DcErrorCode.ORDER_NOT_FOUND || failure.isRetryable()) {
                throw failure;
            }
            var error = DcErrorCode.ORDER_NOT_FOUND;
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(com.deepcommerce.common.web.dto.Result.error(error.getCode(), error.getMessage()));
        }
    }

    @GetMapping
    public ResponseEntity<?> listOrders(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        // A checkout delegation is for one linked order. Staff lists require Management grants.
        requireLegacyAccess();
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        Page<Order> orders = orderService.listOrders(pageable, status);
        return ResponseEntity.ok(Result.ok(orders, TraceContext.getOrCreate()));
    }

    // Checkout grants cover creation and linked detail only. Never fall back to an unscoped ID.
    private void requireLegacyAccess() {
        if (checkout.enabled()) throw new LegacyAccessDenied();
    }

    private static final class LegacyAccessDenied extends RuntimeException {}

    @ExceptionHandler(LegacyAccessDenied.class)
    ResponseEntity<?> denyLegacyAccess() {
        var error = DcErrorCode.FORBIDDEN;
        return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore())
                .body(com.deepcommerce.common.web.dto.Result.error(error.getCode(), error.getMessage()));
    }

    @PostMapping("/{id}/confirm")
    public Result<Order> confirmOrder(@PathVariable Long id) {
        requireLegacyAccess();
        Order order = orderService.confirmOrder(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/cancel")
    public Result<Order> cancelOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyAccess();
        String reason = request.getOrDefault("reason", "Customer request");
        Order order = orderService.cancelOrder(id, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/risk-decision")
    public Result<Order> riskDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyAccess();
        String decision = request.get("decision");
        String reason = request.get("reason");
        Order order = orderService.setRiskDecision(id, decision, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/ecom-decision")
    public Result<Order> ecomDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyAccess();
        String decision = request.get("decision");
        String comment = request.get("comment");
        Order order = orderService.ecomDecision(id, decision, comment);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/actions")
    public Result<Order> applyActions(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        requireLegacyAccess();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> actions = (List<Map<String, Object>>) request.get("actions");
        Order order = orderService.applyActions(id, actions);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/hold")
    public Result<Order> holdOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyAccess();
        String reason = request.getOrDefault("reason", "Manual hold");
        Order order = orderService.holdOrder(id, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/release-hold")
    public Result<Order> releaseHold(@PathVariable Long id) {
        requireLegacyAccess();
        Order order = orderService.releaseHold(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/returns")
    public Result<Order> createReturn(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        requireLegacyAccess();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        Order order = orderService.createReturn(id, items);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/returns/{id}/audit")
    public Result<Order> auditReturn(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyAccess();
        String decision = request.get("decision");
        Order order = orderService.auditReturn(id, decision);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/returns/{id}/reset")
    public Result<Order> resetReturn(@PathVariable Long id) {
        requireLegacyAccess();
        Order order = orderService.resetReturn(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @GetMapping("/{id}/replacement/eligible")
    public Result<Map<String, Object>> checkReplacementEligible(@PathVariable Long id) {
        requireLegacyAccess();
        Map<String, Object> result = orderService.checkReplacementEligible(id);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/replacement")
    public Result<Order> createReplacement(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        requireLegacyAccess();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        Order order = orderService.createReplacement(id, items);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/staged-edit")
    public Result<Order> stagedEdit(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        requireLegacyAccess();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> edits = (List<Map<String, Object>>) request.get("edits");
        Order order = orderService.stagedEdit(id, edits);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @PostMapping("/{id}/reship")
    public Result<Order> createReship(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        requireLegacyAccess();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        String reason = (String) request.getOrDefault("reason", "Missing item");
        Order order = orderService.createReship(id, items, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }
}
