package com.deepcommerce.apps.management.ciam;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.apps.management.identity.SocialAccountBindingService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/identity/ciam")
@RequiredArgsConstructor
public class CiamController {

    private final CiamService ciamService;

    @Autowired(required = false)
    private SocialAccountBindingService bindingService;

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/otp/request")
    public ResponseEntity<?> requestOtp(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(ciamService.requestOtp(body), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/otp/verify")
    public ResponseEntity<?> verifyOtp(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(ciamService.verifyOtp(body), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|sc:config:edit|oc:customer:view")
    @PostMapping("/otp/step-up/verify")
    public ResponseEntity<?> verifyStepUp(@RequestBody(required = false) Map<String, Object> body) {
        String token = body == null || body.get("stepUpToken") == null ? null : String.valueOf(body.get("stepUpToken"));
        return execute(() -> Result.ok(ciamService.requireStepUpToken(token), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/social/auto-bind")
    public ResponseEntity<?> autoBindSocial(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> {
            String token = body == null || body.get("stepUpToken") == null ? null : String.valueOf(body.get("stepUpToken"));
            Map<String, Object> verified = ciamService.requireStepUpToken(token);
            String customerId = body != null && body.get("customerId") != null
                ? String.valueOf(body.get("customerId")).trim() : (String) verified.get("customerId");
            if (customerId == null || customerId.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "customerId is required for social binding");
            }
            if (bindingService == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "social binding service unavailable");
            }
            String provider = body != null && body.get("provider") != null
                ? String.valueOf(body.get("provider")) : "keycloak";
            String subject = body != null && body.get("providerSubject") != null
                ? String.valueOf(body.get("providerSubject"))
                : (body != null && body.get("subject") != null ? String.valueOf(body.get("subject")) : null);
            Map<String, Object> binding = bindingService.bind(customerId, provider, subject,
                body != null && body.get("openid") != null ? String.valueOf(body.get("openid")) : null,
                body != null && body.get("unionid") != null ? String.valueOf(body.get("unionid")) : null,
                body != null && body.get("email") != null ? String.valueOf(body.get("email")) : null,
                body != null && body.get("displayName") != null ? String.valueOf(body.get("displayName")) : null,
                body != null && body.get("profileConsent") instanceof Boolean b ? b : Boolean.TRUE);
            Map<String, Object> out = new java.util.LinkedHashMap<>();
            out.put("autoBound", true);
            out.put("stepUpVerified", true);
            out.put("customerId", customerId);
            out.put("binding", binding);
            return Result.ok(out, TraceContext.getOrCreate());
        });
    }

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/sessions")
    public ResponseEntity<?> issueSession(@RequestBody(required = false) Map<String, Object> body) {
        return execute(() -> Result.ok(ciamService.issueSession(body), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|sc:config:edit|oc:customer:view")
    @GetMapping("/sessions")
    public ResponseEntity<?> listSessions(@RequestParam String customerId) {
        return execute(() -> Result.ok(ciamService.listSessions(customerId), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:view|sc:config:edit|oc:customer:view")
    @GetMapping("/sessions/{sessionId}/check")
    public ResponseEntity<?> checkSession(@PathVariable String sessionId) {
        return execute(() -> Result.ok(ciamService.checkSession(sessionId), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/sessions/{sessionId}/revoke")
    public ResponseEntity<?> revokeSession(@PathVariable String sessionId,
                                           @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return execute(() -> Result.ok(ciamService.revokeSession(sessionId, reason), TraceContext.getOrCreate()));
    }

    @RequirePermission("sc:config:edit|oc:customer:edit")
    @PostMapping("/customers/{customerId}/delete")
    public ResponseEntity<?> deleteCustomer(@PathVariable String customerId) {
        return execute(() -> Result.ok(ciamService.deleteCustomer(customerId), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> execute(java.util.function.Supplier<Result<?>> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (DcException e) {
            HttpStatus status = switch (e.getErrorCode()) {
                case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> (e.getMessage() != null && e.getMessage().contains("rate limit"))
                    ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.CONFLICT;
                case INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
        }
    }
}
