package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.apps.integration.connector.spoke.SpokeOperationsService;
import com.deepcommerce.apps.integration.connector.spoke.SpokeTelemetry;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * External spoke operation endpoints: OMS full-chain operations, CRM identity check,
 * Carrier address/pickup/tracking, plus spoke transport telemetry.
 */
@RestController
@RequestMapping("/api/v1/integrations")
@Profile("integration-api")
@RequiredArgsConstructor
public class SpokeOperationsController {

    private final SpokeOperationsService operationsService;
    private final SpokeTelemetry telemetry;

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/handoff")
    public ResponseEntity<?> omsHandoff(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                        @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsHandoff(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/orders/{orderNo}/cancel")
    public ResponseEntity<?> omsCancel(@PathVariable String orderNo,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsCancel(orderNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/orders/{orderNo}/modify")
    public ResponseEntity<?> omsModify(@PathVariable String orderNo,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsModify(orderNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/oms/orders/{orderNo}")
    public ResponseEntity<?> omsStatus(@PathVariable String orderNo) {
        return execute(() -> operationsService.omsStatus(orderNo));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/inventory/sync")
    public ResponseEntity<?> omsInventorySync(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsInventorySync(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/oms/inventory/availability")
    public ResponseEntity<?> omsInventoryAvailability(@RequestParam("sku") String sku,
                                                      @RequestParam(required = false) String nodeCode) {
        return execute(() -> operationsService.omsInventoryAvailability(sku, nodeCode));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/oms/inventory/feed")
    public ResponseEntity<?> omsInventoryFeed(@RequestParam(required = false) String since) {
        return execute(() -> operationsService.omsInventoryFeed(since));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/inventory/reserve")
    public ResponseEntity<?> omsInventoryReserve(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsInventoryReserve(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/inventory/release")
    public ResponseEntity<?> omsInventoryRelease(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsInventoryRelease(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/inventory/convert")
    public ResponseEntity<?> omsInventoryConvert(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsInventoryConvert(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/inventory/restock")
    public ResponseEntity<?> omsInventoryRestock(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsInventoryRestock(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/oms/inventory/reservations/{reservationNo}")
    public ResponseEntity<?> omsInventoryReservationStatus(@PathVariable String reservationNo) {
        return execute(() -> operationsService.omsInventoryReservationStatus(reservationNo));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/orders/{orderNo}/return")
    public ResponseEntity<?> omsReturn(@PathVariable String orderNo,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsReturn(orderNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/orders/{orderNo}/exchange")
    public ResponseEntity<?> omsExchange(@PathVariable String orderNo,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                         @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsExchange(orderNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/preorder")
    public ResponseEntity<?> omsPreorder(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                         @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsPreorder(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/preorder/{preorderNo}/cancel")
    public ResponseEntity<?> omsPreorderCancel(@PathVariable String preorderNo,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsPreorderCancel(preorderNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/oms/customization/options")
    public ResponseEntity<?> omsCustomizationOptions(@RequestParam("sku") String sku) {
        return execute(() -> operationsService.omsCustomizationOptions(sku));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/oms/fapiao")
    public ResponseEntity<?> omsFapiao(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.omsFapiao(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/antifraud/evaluate")
    public ResponseEntity<?> antifraudEvaluate(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.antifraudEvaluate(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/crm/identity-verify")
    public ResponseEntity<?> crmIdentityVerify(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                               @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.crmIdentityVerify(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/carrier/address/validate")
    public ResponseEntity<?> carrierValidateAddress(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.carrierValidateAddress(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/carrier/pickups")
    public ResponseEntity<?> carrierPickup(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                           @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.carrierPickup(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/carrier/rates")
    public ResponseEntity<?> carrierRates(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                          @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.carrierRates(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/carrier/labels")
    public ResponseEntity<?> carrierLabel(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                          @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.carrierCreateLabel(body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:operate")
    @PostMapping("/carrier/pickups/{bookingNo}/cancel")
    public ResponseEntity<?> carrierCancelPickup(@PathVariable String bookingNo,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> operationsService.carrierCancelPickup(bookingNo, body, idempotencyKey));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/carrier/tracking/{trackingNo}")
    public ResponseEntity<?> carrierTracking(@PathVariable String trackingNo) {
        return execute(() -> operationsService.carrierTracking(trackingNo));
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/spokes/telemetry")
    public ResponseEntity<?> telemetry() {
        return ResponseEntity.ok(Result.ok(Map.of("spokes", telemetry.snapshot()), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.toLowerCase().contains("scope")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Result.error("TENANT_SCOPE_REQUIRED", message, TraceContext.getOrCreate()));
            }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", message, TraceContext.getOrCreate()));
        }
    }

    private ResponseEntity<?> error(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
