package com.deepcommerce.omsbaisonadapter.adapter;

import com.deepcommerce.omsbaisonadapter.callback.BaisonCallbackHandler;
import com.deepcommerce.platform.error.DcException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/**
 * Baison OMS webhook callback endpoint for order status updates.
 * All validation, audit and outbox work is delegated to {@link BaisonCallbackHandler}.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/baison")
public class BaisonOmsCallbackController {

    private final BaisonCallbackHandler callbackHandler;

    @PostMapping("/status")
    public ResponseEntity<String> handleStatus(
            @RequestBody String body,
            @RequestHeader(value = "X-Baison-Sign", required = false) String signature,
            @RequestHeader(value = "X-Baison-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-CE-Tenant-Id", required = false) String ceTenantId,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantIdHeader,
            HttpServletRequest request) {

        String tenantId = firstNonBlank(ceTenantId, tenantIdHeader);
        String remoteIp = resolveRemoteIp(request);
        log.info("Baison status callback received tenant={}", tenantId);

        try {
            callbackHandler.handle(tenantId, body, signature, timestamp, remoteIp);
            return ResponseEntity.ok("{\"code\":\"0\",\"msg\":\"success\"}");
        } catch (DcException e) {
            log.warn("Baison callback rejected: {}", e.getMessage());
            HttpStatus status = isAuthRejection(e.getMessage()) ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status)
                    .body("{\"code\":\"REJECTED\",\"msg\":\"Callback rejected\"}");
        } catch (Exception e) {
            log.error("Baison callback processing failed", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("{\"code\":\"ERROR\",\"msg\":\"Callback processing failed\"}");
        }
    }

    private static boolean isAuthRejection(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("signature") || lower.contains("ip not whitelisted");
    }

    private static String resolveRemoteIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = firstNonBlank(request.getHeader("X-Forwarded-For"));
        if (forwarded != null) {
            int comma = forwarded.indexOf(',');
            return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        String realIp = firstNonBlank(request.getHeader("X-Real-IP"));
        if (realIp != null) {
            return realIp;
        }
        return request.getRemoteAddr();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return null;
    }
}
