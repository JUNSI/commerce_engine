package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/identity/access")
@RequiredArgsConstructor
public class ChannelIdentityController {

    private final ChannelIdentityService service;

    @RequirePermission("sc:config:edit")
    @PostMapping("/clients")
    public ResponseEntity<?> createClient(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.createClient(body));
    }

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping("/clients")
    public ResponseEntity<?> listClients() {
        return executeList(() -> service.listClients());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/clients/{clientId}/revoke")
    public ResponseEntity<?> revokeClient(@PathVariable String clientId) {
        return execute(() -> service.revokeClient(clientId));
    }

    @RequirePermission("sc:config:view|sc:config:edit|ic:adapter:view")
    @PostMapping("/validate")
    public ResponseEntity<?> validateClient(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.validateClient(body));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/devices")
    public ResponseEntity<?> bindDevice(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.bindDevice(body));
    }

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping("/devices")
    public ResponseEntity<?> listDevices() {
        return executeList(() -> service.listDevices());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/devices/{deviceId}/revoke")
    public ResponseEntity<?> revokeDevice(@PathVariable String deviceId) {
        return execute(() -> service.revokeDevice(deviceId));
    }

    @RequirePermission("sc:config:view|sc:config:edit|ic:adapter:view")
    @PostMapping("/devices/validate")
    public ResponseEntity<?> validateDevice(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.validateDevice(body));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/partners")
    public ResponseEntity<?> registerPartner(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> service.registerPartner(body));
    }

    @RequirePermission("sc:config:view|sc:config:edit")
    @GetMapping("/partners")
    public ResponseEntity<?> listPartners() {
        return executeList(() -> service.listPartners());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/partners/{partnerId}/approve")
    public ResponseEntity<?> approvePartner(@PathVariable String partnerId) {
        return execute(() -> service.approvePartner(partnerId));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/partners/{partnerId}/suspend")
    public ResponseEntity<?> suspendPartner(@PathVariable String partnerId) {
        return execute(() -> service.suspendPartner(partnerId));
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/partners/{partnerId}/offboard")
    public ResponseEntity<?> offboardPartner(@PathVariable String partnerId) {
        return execute(() -> service.offboardPartner(partnerId));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Map<String, Object>> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> (e.getMessage() != null && e.getMessage().contains("rate limit"))
                    ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.CONFLICT;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        }
    }

    private ResponseEntity<?> executeList(java.util.function.Supplier<?> action) {
        try {
            return ResponseEntity.ok(Result.ok(action.get(), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return execute(() -> { throw e; });
        }
    }
}
