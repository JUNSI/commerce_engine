package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Profile("commerce-api")
@RequestMapping("/api/v1/inventory/reservations")
@RequiredArgsConstructor
public class InventoryReservationController {

    private final InventoryReservationService service;

    @RequirePermission("oc:inventory:view|oc:order:view")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(value = "orderNo", required = false) String orderNo) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.list(scope, orderNo), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle|oc:inventory:adjust")
    @PostMapping("/reserve")
    public ResponseEntity<?> reserve(@RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            List<InventoryReservationService.ReservationItem> items = items(body);
            Integer expiresInSeconds = body != null && body.get("expiresInSeconds") instanceof Number n
                ? n.intValue() : null;
            List<InventoryReservation> result = service.reserveOrder(scope,
                text(body == null ? null : body.get("orderNo")), items,
                text(body == null ? null : body.get("storeCode")),
                text(body == null ? null : body.get("channel")), expiresInSeconds);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("data", result.stream().map(this::view).toList());
            out.put("total", result.size());
            return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok(out, TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle|oc:inventory:adjust")
    @PostMapping("/release")
    public ResponseEntity<?> release(@RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            List<InventoryReservation> result = service.releaseOrder(scope,
                text(body == null ? null : body.get("orderNo")),
                text(body == null ? null : body.get("reason")));
            return ResponseEntity.ok(Result.ok(Map.of("data", result.stream().map(this::view).toList(),
                "total", result.size()), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle|oc:inventory:adjust")
    @PostMapping("/convert")
    public ResponseEntity<?> convert(@RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            List<InventoryReservation> result = service.convertOrder(scope,
                text(body == null ? null : body.get("orderNo")));
            return ResponseEntity.ok(Result.ok(Map.of("data", result.stream().map(this::view).toList(),
                "total", result.size()), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:inventory:adjust")
    @PostMapping("/adjust")
    public ResponseEntity<?> adjust(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(Result.ok(service.adjust(TransactionScopeContext.require(), body),
                TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:order:handle|oc:inventory:adjust")
    @PostMapping("/expire")
    public ResponseEntity<?> expire() {
        try {
            service.requireEnabled();
            return ResponseEntity.ok(Result.ok(Map.of("expired", service.expireDue()), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @RequirePermission("oc:inventory:view|ic:rec:handle")
    @PostMapping("/reconcile")
    public ResponseEntity<?> reconcile(@RequestBody(required = false) Map<String, Object> body) {
        try {
            TransactionScope scope = TransactionScopeContext.require();
            return ResponseEntity.ok(Result.ok(service.reconcile(scope,
                text(body == null ? null : body.get("orderNo"))), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    @SuppressWarnings("unchecked")
    private List<InventoryReservationService.ReservationItem> items(Map<String, Object> body) {
        List<InventoryReservationService.ReservationItem> items = new ArrayList<>();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "reservation body is required");
        Object rawItems = body.get("items");
        if (rawItems instanceof List<?> list && !list.isEmpty()) {
            for (Object raw : list) {
                if (!(raw instanceof Map<?, ?> map)) continue;
                String sku = text(map.get("sku"));
                int qty = map.get("quantity") instanceof Number n ? n.intValue() : 0;
                items.add(new InventoryReservationService.ReservationItem(sku, qty));
            }
        } else {
            String sku = text(body.get("sku"));
            int qty = body.get("quantity") instanceof Number n ? n.intValue() : 0;
            items.add(new InventoryReservationService.ReservationItem(sku, qty));
        }
        return items;
    }

    private Map<String, Object> view(InventoryReservation r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("reservationNo", r.getReservationNo());
        v.put("orderNo", r.getOrderNo());
        v.put("sku", r.getSku());
        v.put("quantity", r.getQuantity());
        v.put("storeCode", r.getStoreCode());
        v.put("channel", r.getChannel());
        v.put("status", r.getStatus());
        v.put("externalReference", r.getExternalReference());
        v.put("expiresAt", r.getExpiresAt());
        v.put("failureReason", r.getFailureReason());
        return v;
    }

    private ResponseEntity<?> error(RuntimeException e) {
        if (e instanceof DcException dc) {
            HttpStatus status = switch (dc.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> HttpStatus.CONFLICT;
                case INVENTORY_INSUFFICIENT -> HttpStatus.CONFLICT;
                case DEPENDENCY_UNAVAILABLE, DOWNSTREAM_ERROR -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(dc.getErrorCode().name(), dc.getMessage(), TraceContext.getOrCreate()));
        }
        if (e instanceof IllegalStateException) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(Result.error("INTERNAL_ERROR", "Inventory reservation operation failed", TraceContext.getOrCreate()));
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
