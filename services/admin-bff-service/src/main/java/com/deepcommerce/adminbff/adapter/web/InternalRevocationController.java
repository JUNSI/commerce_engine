package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.domain.security.RevokedIdentity;
import com.deepcommerce.adminbff.domain.security.RevokedIdentityRepository;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.common.web.security.InternalServiceAuth;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Internal identity-revocation endpoint consumed by management-runtime MyAccess sync.
 * Uses a dedicated internal service token (never trusted headers) and is excluded from
 * the admin JWT interceptor path. Disabled by default via ce.admin.identity.revocation.enabled.
 */
@RestController
@RequestMapping("/admin/api/v1/internal/revocations")
@RequiredArgsConstructor
@RequirePermission("sc:role:edit")
public class InternalRevocationController {

    private final RevokedIdentityRepository repository;
    private final AuditService auditService;

    @Value("${ce.admin.identity.revocation.enabled:false}")
    private boolean enabled;

    @Value("${ce.admin.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    @Value("${ce.internal.auth.signing-enabled:false}")
    private boolean signingEnabled;

    @Value("${ce.internal.auth.signing-secret:${CE_INTERNAL_SIGNING_SECRET:}}")
    private String signingSecret;

    @Value("${ce.internal.auth.signing-secret-previous:${CE_INTERNAL_SIGNING_SECRET_PREVIOUS:}}")
    private String signingSecretPrevious;

    @Value("${ce.internal.auth.require-nonce:true}")
    private boolean requireNonce;

    @Value("${ce.internal.auth.tolerance-seconds:300}")
    private long signingToleranceSeconds;

    @PostMapping
    public Result<Map<String, Object>> revoke(
            @RequestHeader(value = "X-CE-Internal-Token", required = false) String providedToken,
            @RequestHeader(value = InternalServiceAuth.HEADER_SERVICE, required = false) String serviceId,
            @RequestHeader(value = InternalServiceAuth.HEADER_SCOPE, required = false) String scope,
            @RequestHeader(value = InternalServiceAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = InternalServiceAuth.HEADER_NONCE, required = false) String nonce,
            @RequestHeader(value = InternalServiceAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) Map<String, Object> body) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "identity revocation is disabled (ce.admin.identity.revocation.enabled=false)");
        }
        if (!tokenValid(providedToken)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Internal service authorization is required");
        }
        if (signingEnabled) {
            String canonicalBody = canonicalBody(body);
            if (requireNonce && (nonce == null || nonce.isBlank())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Internal service nonce is required for replay protection");
            }
            java.util.List<String> secrets = new java.util.ArrayList<>();
            if (signingSecret != null && !signingSecret.isBlank()) secrets.add(signingSecret);
            if (signingSecretPrevious != null && !signingSecretPrevious.isBlank()) secrets.add(signingSecretPrevious);
            boolean valid = InternalServiceAuth.verifyWithAnyKey(secrets, signingToleranceSeconds,
                serviceId, scope, "POST", "/admin/api/v1/internal/revocations", canonicalBody,
                timestamp, nonce, signature)
                && InternalServiceAuth.scopeAllowed(scope, "identity:sync");
            if (!valid) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Internal service signature invalid, expired/replayed or missing identity:sync scope");
            }
        }
        String subject = text(body, "subject");
        String username = text(body, "username");
        String externalId = text(body, "externalId");
        if (subject == null && username == null && externalId == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "subject, username or externalId is required");
        }
        RevokedIdentity existing = null;
        if (subject != null) existing = repository.findAll().stream()
                .filter(r -> subject.equals(r.getSubject())).findFirst().orElse(null);
        if (existing == null && username != null) existing = repository.findAll().stream()
                .filter(r -> username.equals(r.getUsername())).findFirst().orElse(null);
        boolean created = existing == null;
        RevokedIdentity entry = created ? new RevokedIdentity() : existing;
        entry.setSubject(subject);
        entry.setUsername(username);
        entry.setExternalId(externalId);
        entry.setTenantId(text(body, "tenantId"));
        entry.setReason(text(body, "reason"));
        entry.setRevokedBy(text(body, "revokedBy"));
        entry.setRevokedAt(LocalDateTime.now());
        RevokedIdentity saved = repository.save(entry);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", saved.getId());
        view.put("subject", saved.getSubject());
        view.put("username", saved.getUsername());
        view.put("externalId", saved.getExternalId());
        view.put("revokedAt", saved.getRevokedAt());
        view.put("created", created);
        try {
            auditService.recordAction("IDENTITY_REVOCATION", firstNonBlank(subject, username, externalId),
                    "REVOKE", firstNonBlank(saved.getRevokedBy(), "myaccess"), "SUCCESS", null,
                    "externalId=" + externalId + ";reason=" + saved.getReason());
        } catch (Exception ignored) {
            // audit failure must not hide the revocation fact; SIEM forwarder still records it
        }
        return Result.ok(view, TraceContext.getOrCreate());
    }

    @PostMapping("/check")
    public Result<Map<String, Object>> check(
            @RequestHeader(value = "X-CE-Internal-Token", required = false) String providedToken,
            @RequestHeader(value = InternalServiceAuth.HEADER_SERVICE, required = false) String serviceId,
            @RequestHeader(value = InternalServiceAuth.HEADER_SCOPE, required = false) String scope,
            @RequestHeader(value = InternalServiceAuth.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = InternalServiceAuth.HEADER_NONCE, required = false) String nonce,
            @RequestHeader(value = InternalServiceAuth.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) Map<String, Object> body) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "identity revocation is disabled (ce.admin.identity.revocation.enabled=false)");
        }
        if (!tokenValid(providedToken)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Internal service authorization is required");
        }
        if (signingEnabled) {
            String canonicalBody = canonicalBody(body);
            if (requireNonce && (nonce == null || nonce.isBlank())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Internal service nonce is required for replay protection");
            }
            java.util.List<String> secrets = new java.util.ArrayList<>();
            if (signingSecret != null && !signingSecret.isBlank()) secrets.add(signingSecret);
            if (signingSecretPrevious != null && !signingSecretPrevious.isBlank()) secrets.add(signingSecretPrevious);
            boolean valid = InternalServiceAuth.verifyWithAnyKey(secrets, signingToleranceSeconds,
                serviceId, scope, "POST", "/admin/api/v1/internal/revocations/check", canonicalBody,
                timestamp, nonce, signature)
                && InternalServiceAuth.scopeAllowed(scope, "identity:sync");
            if (!valid) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Internal service signature invalid, expired/replayed or missing identity:sync scope");
            }
        }
        String subject = text(body, "subject");
        String username = text(body, "username");
        boolean revoked = false;
        String matchedBy = null;
        if (subject != null && repository.existsBySubject(subject)) {
            revoked = true;
            matchedBy = "subject";
        } else if (username != null && repository.existsByUsername(username)) {
            revoked = true;
            matchedBy = "username";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subject", subject);
        out.put("username", username);
        out.put("revoked", revoked);
        out.put("matchedBy", matchedBy);
        return Result.ok(out, TraceContext.getOrCreate());
    }

    private boolean tokenValid(String providedToken) {
        if (internalServiceToken == null || internalServiceToken.isBlank()
                || providedToken == null || providedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                internalServiceToken.getBytes(StandardCharsets.UTF_8),
                providedToken.getBytes(StandardCharsets.UTF_8));
    }

    private static String canonicalBody(Map<String, Object> body) {
        if (body == null) return "";
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
        } catch (Exception e) {
            return "";
        }
    }

    private static String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String value = String.valueOf(body.get(key)).trim();
        return value.isEmpty() ? null : value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
