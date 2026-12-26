package com.deepcommerce.configuration.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.PolicyCrypto;
import com.deepcommerce.configuration.application.service.PolicyReleaseService;
import com.deepcommerce.configuration.application.service.PolicySnapshotVerifier;
import com.deepcommerce.configuration.application.service.PolicyVerificationException;
import com.deepcommerce.configuration.application.service.WorkspaceTokenService;
import com.deepcommerce.configuration.domain.entity.PolicyRelease;
import com.deepcommerce.configuration.domain.entity.PolicyReleaseAudit;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.jwt.JwtVerifier;
import com.deepcommerce.platform.security.role.Role;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * REST API for versioned management policy release governance.
 * All mutation actors are derived from the verified JWT subject, never from request bodies.
 */
@RestController
@RequestMapping("/api/v1/policy-releases")
@RequiredArgsConstructor
public class PolicyReleaseController {

    private final PolicyReleaseService policyReleaseService;
    private final com.deepcommerce.configuration.application.service.PolicyImpactService policyImpactService;
    private final PolicySnapshotVerifier snapshotVerifier;
    private final WorkspaceTokenService workspaceTokenService;

    @Autowired
    private Environment environment;

    @PostMapping
    public Result<PolicyRelease> createDraft(@RequestBody Map<String, Object> request,
                                             @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:create");
        String requestTenant = firstText(request, "tenantId", "tenant");
        String requestMaison = firstText(request, "maisonId", "maison");
        if (requestTenant == null) requestTenant = token.tenant();
        if (requestMaison == null) {
            requestMaison = tokenMaison(token) != null && !tokenMaison(token).isBlank() ? tokenMaison(token) : requestTenant;
        }
        requireScopeTenant(token, requestTenant, requestMaison);
        PolicyRelease release = policyReleaseService.createDraft(
                requestTenant,
                requestMaison,
                firstText(request, "marketId", "market"),
                firstText(request, "sellingEntityId", "sellingEntity"),
                firstText(request, "channel", "channelType"),
                firstText(request, "storeCode", "store"),
                contentJson(request),
                token.subject());
        return Result.ok(release, TraceContext.getOrCreate());
    }

    @PostMapping("/drafts")
    public Result<PolicyRelease> createDraftAlias(@RequestBody Map<String, Object> request,
                                                  @RequestHeader(value = "Authorization", required = false) String authorization) {
        return createDraft(request, authorization);
    }

    @PostMapping("/{releaseNo}/validate")
    public Result<PolicyRelease> validateRelease(@PathVariable String releaseNo,
                                                 @RequestBody(required = false) Map<String, Object> request,
                                                 @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:validate");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.validate(releaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/approve")
    public Result<PolicyRelease> approveRelease(@PathVariable String releaseNo,
                                                @RequestBody(required = false) Map<String, Object> request,
                                                @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:approve");
        requireReleaseScope(token, releaseNo);
        PolicyRelease release = policyReleaseService.approve(
                releaseNo, token.subject(), firstText(request, "comment", "reason"));
        return Result.ok(release, TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/reject")
    public Result<PolicyRelease> rejectRelease(@PathVariable String releaseNo,
                                               @RequestBody(required = false) Map<String, Object> request,
                                               @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:approve");
        requireReleaseScope(token, releaseNo);
        PolicyRelease release = policyReleaseService.reject(
                releaseNo, token.subject(), firstText(request, "reason", "comment"));
        return Result.ok(release, TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/discard")
    public Result<PolicyRelease> discardRelease(@PathVariable String releaseNo,
                                                @RequestBody(required = false) Map<String, Object> request,
                                                @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:revoke");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.discard(releaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/prepare")
    public Result<PolicyRelease> prepareRelease(@PathVariable String releaseNo,
                                                @RequestBody(required = false) Map<String, Object> request,
                                                @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:prepare");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.prepare(releaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/activate")
    public Result<PolicyRelease> activateRelease(@PathVariable String releaseNo,
                                                 @RequestBody(required = false) Map<String, Object> request,
                                                 @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:activate");
        requireReleaseScope(token, releaseNo);
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            environment, "POLICY_ACTIVATE", "POLICY", releaseNo, null);
        LocalDateTime expiresAt = parseExpiresAt(request);
        PolicyRelease release;
        if (expiresAt != null) {
            release = policyReleaseService.activate(releaseNo, token.subject(), expiresAt);
        } else {
            release = policyReleaseService.activate(releaseNo, token.subject());
        }
        return Result.ok(release, TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/revoke")
    public Result<PolicyRelease> revokeRelease(@PathVariable String releaseNo,
                                               @RequestBody(required = false) Map<String, Object> request,
                                               @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:revoke");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.revoke(releaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @PostMapping("/{releaseNo}/rollback")
    public Result<PolicyRelease> rollbackRelease(@PathVariable String releaseNo,
                                                 @RequestBody(required = false) Map<String, Object> request,
                                                 @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:rollback");
        requireReleaseScope(token, releaseNo);
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            environment, "POLICY_ROLLBACK", "POLICY", releaseNo, null);
        String tenantId = firstText(request, "tenantId", "tenant");
        String maisonId = firstText(request, "maisonId", "maison");
        if (!PolicyCrypto.isBlank(tenantId) && !PolicyCrypto.isBlank(maisonId)) {
            requireScopeTenant(token, tenantId, maisonId);
            return Result.ok(policyReleaseService.rollback(
                    tenantId, maisonId,
                    firstText(request, "marketId", "market"),
                    firstText(request, "sellingEntityId", "sellingEntity"),
                    releaseNo, token.subject()), TraceContext.getOrCreate());
        }
        return Result.ok(policyReleaseService.rollback(releaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @PostMapping("/rollback")
    public Result<PolicyRelease> rollback(@RequestBody Map<String, Object> request,
                                          @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:rollback");
        String targetReleaseNo = firstText(request, "targetReleaseNo", "releaseNo");
        if (targetReleaseNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "targetReleaseNo is required");
        }
        requireReleaseScope(token, targetReleaseNo);
        String tenantId = firstText(request, "tenantId", "tenant");
        String maisonId = firstText(request, "maisonId", "maison");
        if (!PolicyCrypto.isBlank(tenantId) && !PolicyCrypto.isBlank(maisonId)) {
            requireScopeTenant(token, tenantId, maisonId);
            return Result.ok(policyReleaseService.rollback(
                    tenantId, maisonId,
                    firstText(request, "marketId", "market"),
                    firstText(request, "sellingEntityId", "sellingEntity"),
                    targetReleaseNo, token.subject()), TraceContext.getOrCreate());
        }
        return Result.ok(policyReleaseService.rollback(targetReleaseNo, token.subject()), TraceContext.getOrCreate());
    }

    @GetMapping
    public Result<List<PolicyRelease>> list(@RequestParam("tenantId") String tenantId,
                                            @RequestParam("maisonId") String maisonId,
                                            @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:read");
        requireScopeTenant(token, tenantId, maisonId);
        return Result.ok(policyReleaseService.list(tenantId, maisonId), TraceContext.getOrCreate());
    }

    @GetMapping("/active")
    public Result<PolicyRelease> active(@RequestParam("tenantId") String tenantId,
                                        @RequestParam("maisonId") String maisonId,
                                        @RequestParam(name = "marketId", required = false) String marketId,
                                        @RequestParam(name = "sellingEntityId", required = false) String sellingEntityId,
                                        @RequestParam(name = "channel", required = false) String channel,
                                        @RequestParam(name = "storeCode", required = false) String storeCode,
                                        @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:read");
        requireScopeTenant(token, tenantId, maisonId);
        PolicyRelease release = channel != null || storeCode != null
            ? policyReleaseService.getActive(tenantId, maisonId, marketId, sellingEntityId, channel, storeCode)
            : policyReleaseService.getActive(tenantId, maisonId, marketId, sellingEntityId);
        return Result.ok(release, TraceContext.getOrCreate());
    }

    @GetMapping("/{releaseNo}")
    public Result<PolicyRelease> get(@PathVariable String releaseNo,
                                     @RequestParam(name = "tenantId", required = false) String tenantId,
                                     @RequestParam(name = "maisonId", required = false) String maisonId,
                                     @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:read");
        requireScopeTenant(token, tenantId, maisonId);
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.getRelease(releaseNo, tenantId, maisonId),
                TraceContext.getOrCreate());
    }

    @GetMapping("/{releaseNo}/impact")
    public Result<Map<String, Object>> impact(@PathVariable String releaseNo,
                                              @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:verify");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyImpactService.analyze(releaseNo), TraceContext.getOrCreate());
    }

    @GetMapping("/{releaseNo}/audit")
    public Result<List<PolicyReleaseAudit>> audit(@PathVariable String releaseNo,
                                                  @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:read");
        requireReleaseScope(token, releaseNo);
        return Result.ok(policyReleaseService.getAuditTrail(releaseNo), TraceContext.getOrCreate());
    }

    @GetMapping("/{releaseNo}/verify")
    public Result<Map<String, Object>> verify(@PathVariable String releaseNo,
                                              @RequestParam(name = "tenantId", required = false) String tenantId,
                                              @RequestParam(name = "maisonId", required = false) String maisonId,
                                              @RequestHeader(value = "Authorization", required = false) String authorization) {
        JwtVerifier.VerifiedToken token = requirePermission(authorization, "policy:release:verify");
        requireScopeTenant(token, tenantId, maisonId);
        requireReleaseScope(token, releaseNo);
        PolicyRelease release = policyReleaseService.getRelease(releaseNo, tenantId, maisonId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("releaseNo", release.getReleaseNo());
        body.put("tenantId", release.getTenantId());
        body.put("maisonId", release.getMaisonId());
        body.put("marketId", release.getMarketId());
        body.put("sellingEntityId", release.getSellingEntityId());
        body.put("status", release.getStatus());
        body.put("contentHash", release.getContentHash());
        body.put("revoked", release.getRevokedAt() != null || "REVOKED".equalsIgnoreCase(release.getStatus()));
        body.put("expired", release.getExpiresAt() != null
                && !LocalDateTime.now().isBefore(release.getExpiresAt()));
        try {
            PolicySnapshotVerifier.VerifiedPolicySnapshot snapshot = snapshotVerifier.verify(release);
            body.put("valid", true);
            body.put("verified", true);
            body.put("signatureValid", true);
            body.put("hashValid", true);
            body.put("reason", null);
            body.put("manifestJson", snapshot.manifestJson());
            body.put("manifestSignature", snapshot.manifestSignature());
            body.put("activatedAt", snapshot.activatedAt());
            body.put("expiresAt", snapshot.expiresAt());
            body.put("verifiedAt", snapshot.verifiedAt());
        } catch (PolicyVerificationException e) {
            body.put("valid", false);
            body.put("verified", false);
            body.put("signatureValid", false);
            body.put("hashValid", false);
            body.put("reason", e.getMessage());
        }
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case FORBIDDEN, UNAUTHORIZED -> e.getErrorCode() == DcErrorCode.UNAUTHORIZED
                    ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            case CONFLICT, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().getCode(), e.getMessage(), TraceContext.getOrCreate()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<Void>> handleIllegalArgument(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.error("400", e.getMessage(), TraceContext.getOrCreate()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Result<Void>> handleIllegalState(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("500", e.getMessage(), TraceContext.getOrCreate()));
    }

    private String tokenMaison(JwtVerifier.VerifiedToken token) {
        if (token == null || token.claims() == null) {
            return null;
        }
        Object value = token.claims().get("maison");
        return value == null ? null : String.valueOf(value);
    }

    private JwtVerifier.VerifiedToken requirePermission(String authorization, String permission) {
        JwtVerifier.VerifiedToken token = requireToken(authorization);
        Set<String> roles = token.roles() == null ? Set.of() : token.roles();
        boolean allowed = roles.stream().anyMatch(roleKey -> {
            Role role = Role.fromKey(roleKey);
            return role != null && (role.hasPermission("*") || role.hasPermission(permission));
        });
        if (!allowed) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Missing permission: " + permission);
        }
        return token;
    }

    private JwtVerifier.VerifiedToken requireToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }
        return workspaceTokenService.verify(authorization);
    }

    private void requireScopeTenant(JwtVerifier.VerifiedToken token, String tenantId, String maisonId) {
        if (tenantId != null && !tenantId.equals(token.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Policy scope does not match authenticated tenant");
        }
        String tokenMaison = tokenMaison(token);
        if (maisonId != null && tokenMaison != null && !tokenMaison.isBlank()
            && !maisonId.equals(tokenMaison)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Policy scope does not match authenticated Maison");
        }
    }

    private void requireReleaseScope(JwtVerifier.VerifiedToken token, String releaseNo) {
        PolicyRelease release = policyReleaseService.getRelease(releaseNo);
        if (!token.tenant().equals(release.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Policy release belongs to another tenant scope");
        }
    }

    private String contentJson(Map<String, Object> request) {
        if (request == null) {
            return null;
        }
        Object value = request.containsKey("contentJson") ? request.get("contentJson") : request.get("content");
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        return PolicyCrypto.toJson(value);
    }

    private String firstText(Map<String, Object> request, String... keys) {
        if (request == null) {
            return null;
        }
        for (String key : keys) {
            Object value = request.get(key);
            if (value != null) {
                String text = String.valueOf(value);
                if (!PolicyCrypto.isBlank(text)) {
                    return text;
                }
            }
        }
        return null;
    }

    private LocalDateTime parseExpiresAt(Map<String, Object> request) {
        if (request == null) {
            return null;
        }
        String text = firstText(request, "expiresAt");
        if (PolicyCrypto.isBlank(text)) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(text), ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid expiresAt timestamp: " + text);
            }
        }
    }
}
