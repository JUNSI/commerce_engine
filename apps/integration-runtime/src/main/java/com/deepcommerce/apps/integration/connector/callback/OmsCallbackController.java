package com.deepcommerce.apps.integration.connector.callback;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public inbound OMS callback endpoint. Ownership filter exempts /callbacks/**; this
 * controller enforces callback signature/timestamp/tenant/replay itself.
 */
@RestController
@RequestMapping("/callbacks/oms")
@RequiredArgsConstructor
public class OmsCallbackController {

    private final OmsCallbackService callbackService;

    @PostMapping("/{provider}")
    public ResponseEntity<?> receive(@PathVariable String provider,
                                     @RequestHeader(value = "X-OMS-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-CE-Integration-Signature", required = false) String altSignature,
                                     @RequestHeader(value = "X-OMS-Timestamp", required = false) String timestamp,
                                     @RequestHeader(value = "X-CE-Integration-Timestamp", required = false) String altTimestamp,
                                     @RequestBody(required = false) String rawBody,
                                     HttpServletRequest http) {
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            Enumeration<String> names = http.getHeaderNames();
            if (names != null) {
                while (names.hasMoreElements()) {
                    String name = names.nextElement();
                    headers.put(name, http.getHeader(name));
                }
            }
            String effectiveSig = signature != null && !signature.isBlank() ? signature : altSignature;
            String effectiveTs = timestamp != null && !timestamp.isBlank() ? timestamp : altTimestamp;
            Map<String, Object> result = callbackService.handle(provider, rawBody, effectiveSig, effectiveTs, headers);
            return ResponseEntity.ok(Result.ok(result, TraceContext.getOrCreate()));
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case CONFLICT -> HttpStatus.CONFLICT;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("INTERNAL_ERROR", "OMS callback processing failed", TraceContext.getOrCreate()));
        }
    }
}
