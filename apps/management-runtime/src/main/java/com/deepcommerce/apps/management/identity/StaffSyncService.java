package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.role.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * R2.3 MyAccess staff sync: inbound push of staff lifecycle facts into the local
 * staff/RBAC mapping tables, plus SCIM 2.0-compatible projection/CRUD and signed webhook.
 *
 * <p>Fail-closed: {@code ce.identity.myaccess.enabled=false} (default) rejects sync.
 * When enabled, the payload is validated and upserted idempotently by externalId.
 * Offboarding (active=false) can push a revocation fact to admin-bff when
 * {@code ce.identity.myaccess.revocation.enabled=true}; a failed revocation never
 * reports success.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffSyncService {

    @Data
    public static class StaffSyncRequest {
        private String externalId;
        private String username;
        private List<String> roles;
        private Boolean active;
        private String reason;
    }

    private final StaffIdentityRepository staffIdentityRepository;
    private final StaffRoleMappingRepository staffRoleMappingRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Value("${ce.identity.myaccess.enabled:false}")
    private boolean enabled;

    @Value("${ce.identity.myaccess.webhook.secret:${CE_MYACCESS_WEBHOOK_SECRET:}}")
    private String webhookSecret;

    @Value("${ce.identity.myaccess.webhook.tolerance-seconds:300}")
    private long webhookToleranceSeconds;

    @Value("${ce.identity.myaccess.revocation.enabled:false}")
    private boolean revocationEnabled;

    @Value("${ce.identity.myaccess.admin-bff-url:${CE_ADMIN_BFF_URL:}}")
    private String adminBffUrl;

    @Value("${ce.internal.service-token:${CE_INTERNAL_SERVICE_TOKEN:}}")
    private String internalServiceToken;

    @Value("${ce.internal.auth.signing-enabled:false}")
    private boolean internalSigningEnabled;

    @Value("${ce.internal.auth.signing-secret:${CE_INTERNAL_SIGNING_SECRET:}}")
    private String internalSigningSecret;

    @Transactional
    public Map<String, Object> sync(StaffSyncRequest request) {
        return sync(request, "API");
    }

    @Transactional
    public Map<String, Object> sync(StaffSyncRequest request, String source) {
        try {
            if (!enabled) {
                throw new DcException(DcErrorCode.FORBIDDEN, "myaccess staff sync module disabled");
            }
            if (request == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync payload is required");
            }
            String externalId = trimToNull(request.getExternalId());
            String username = trimToNull(request.getUsername());
            if (externalId == null || username == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync requires externalId and username");
            }
            if (request.getActive() == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync requires an explicit active flag");
            }
            List<String> roles = normalizeRoles(request.getRoles());

            if (Boolean.FALSE.equals(request.getActive())) {
                pushRevocation(externalId, username, request.getReason() == null ? "offboarded via " + source : request.getReason());
            }

            var existing = staffIdentityRepository.findByExternalId(externalId);
            boolean created = existing.isEmpty();
            StaffIdentity staff = existing.orElseGet(StaffIdentity::new);
            staff.setExternalId(externalId);
            staff.setUsername(username);
            staff.setActive(request.getActive());
            staff.setSource("MYACCESS");
            staff.setLastSyncedAt(LocalDateTime.now());
            staffIdentityRepository.save(staff);

            staffRoleMappingRepository.deleteByExternalId(externalId);
            List<StaffRoleMapping> mappings = new ArrayList<>();
            for (String roleKey : roles) {
                StaffRoleMapping mapping = new StaffRoleMapping();
                mapping.setExternalId(externalId);
                mapping.setRoleKey(roleKey);
                mappings.add(mapping);
            }
            staffRoleMappingRepository.saveAll(mappings);

            log.info("MyAccess staff sync {} externalId={} active={} roles={} source={}",
                created ? "created" : "updated", externalId, request.getActive(), roles, source);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("externalId", externalId);
            view.put("username", username);
            view.put("active", request.getActive());
            view.put("roles", roles);
            view.put("outcome", created ? "CREATED" : "UPDATED");
            view.put("source", "MYACCESS");
            view.put("syncedAt", staff.getLastSyncedAt());
            if (!Boolean.TRUE.equals(request.getActive())) {
                view.put("revoked", revocationEnabled);
            }
            audit(externalId, Boolean.TRUE.equals(request.getActive()) ? "SYNC_SUCCESS" : "OFFBOARDED", "SUCCESS",
                "username=" + username + ";roles=" + roles + ";source=" + source + ";active=" + request.getActive());
            return view;
        } catch (DcException e) {
            audit(request == null ? null : request.getExternalId(), "SYNC_FAILED", "FAILURE", e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            audit(request == null ? null : request.getExternalId(), "SYNC_FAILED", "FAILURE", e.getMessage());
            throw e;
        }
    }

    private void pushRevocation(String externalId, String username, String reason) {
        if (!revocationEnabled) {
            return;
        }
        if (adminBffUrl == null || adminBffUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "MyAccess revocation enabled but ce.identity.myaccess.admin-bff-url is not configured");
        }
        if (internalServiceToken == null || internalServiceToken.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "MyAccess revocation requires ce.internal.service-token");
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("externalId", externalId);
            body.put("username", username);
            body.put("reason", reason);
            body.put("revokedBy", "myaccess");
            String json = objectMapper.writeValueAsString(body);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-CE-Internal-Token", internalServiceToken);
            if (internalSigningEnabled) {
                String nonce = com.deepcommerce.common.web.security.InternalServiceAuth.newNonce();
                Map<String, String> signature = com.deepcommerce.common.web.security.InternalServiceAuth.signWithNonce(
                    internalSigningSecret, "management-runtime", "identity:sync",
                    "POST", "/admin/api/v1/internal/revocations", json, Instant.now(), nonce);
                headers.putAll(signature);
            }
            InternalHttpClient.Response response = InternalHttpClient.postJson(
                adminBffUrl.replaceAll("/+$", "") + "/admin/api/v1/internal/revocations",
                json, headers, Duration.ofSeconds(3));
            if (response.status() < 200 || response.status() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "admin-bff identity revocation failed with HTTP " + response.status());
            }
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "admin-bff identity revocation failed: " + e.getMessage());
        }
    }

    /** C-04 periodic SCIM reconciliation against an authoritative user/role export. */
    @Transactional
    public Map<String, Object> reconcile(Map<String, Object> body) {
        requireEnabled();
        boolean apply = body == null || !(body.get("apply") instanceof Boolean b) || b;
        Object rawUsers = body == null ? null : body.get("users");
        if (!(rawUsers instanceof List<?> incoming)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "users array is required for SCIM reconciliation");
        }
        Map<String, Map<String, Object>> authoritative = new LinkedHashMap<>();
        List<Map<String, Object>> rejected = new ArrayList<>();
        for (Object raw : incoming) {
            if (!(raw instanceof Map<?, ?> map)) continue;
            Map<String, Object> user = castMap(map);
            String externalId = scimExternalId(user);
            String username = text(user.get("username"), text(user.get("userName"), null));
            if (externalId == null || username == null) {
                rejected.add(Map.of("externalId", externalId == null ? "" : externalId,
                    "reason", "externalId and username are required"));
                continue;
            }
            try {
                normalizeRoles(extractRoles(user.get("roles")));
            } catch (DcException e) {
                rejected.add(Map.of("externalId", externalId, "reason", e.getMessage()));
                continue;
            }
            authoritative.put(externalId, user);
        }
        int created = 0, updated = 0, deactivated = 0, repaired = 0;
        List<Map<String, Object>> details = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : authoritative.entrySet()) {
            String externalId = entry.getKey();
            Map<String, Object> user = entry.getValue();
            String username = text(user.get("username"), text(user.get("userName"), null));
            List<String> roles = normalizeRoles(extractRoles(user.get("roles")));
            Object activeRaw = user.get("active");
            boolean active = activeRaw instanceof Boolean b ? b : parseBoolean(activeRaw);
            var existing = staffIdentityRepository.findByExternalId(externalId);
            List<String> existingRoles = staffRoleMappingRepository.findByExternalId(externalId).stream()
                .map(StaffRoleMapping::getRoleKey).sorted().toList();
            boolean drifted = existing.isEmpty()
                || !username.equals(existing.get().getUsername())
                || !Boolean.valueOf(active).equals(existing.get().getActive())
                || !existingRoles.equals(roles.stream().sorted().toList());
            if (!drifted) continue;
            repaired++;
            if (!apply) {
                details.add(Map.of("externalId", externalId, "planned", true, "active", active, "roles", roles));
                continue;
            }
            StaffSyncRequest request = new StaffSyncRequest();
            request.setExternalId(externalId);
            request.setUsername(username);
            request.setActive(active);
            request.setRoles(roles);
            request.setReason("SCIM reconciliation");
            Map<String, Object> result = sync(request, "SCIM_RECONCILE");
            if ("CREATED".equals(result.get("outcome"))) created++; else updated++;
            details.add(Map.of("externalId", externalId, "outcome", result.get("outcome"),
                "active", active, "roles", roles));
        }
        // Missing from authoritative export -> deactivate locally (revocation push if enabled).
        for (StaffIdentity local : staffIdentityRepository.findAll()) {
            if (authoritative.containsKey(local.getExternalId())) continue;
            if (!Boolean.TRUE.equals(local.getActive())) continue;
            repaired++;
            if (!apply) {
                details.add(Map.of("externalId", local.getExternalId(), "planned", true, "deactivate", true));
                continue;
            }
            StaffSyncRequest request = new StaffSyncRequest();
            request.setExternalId(local.getExternalId());
            request.setUsername(local.getUsername());
            request.setActive(false);
            request.setRoles(List.of());
            request.setReason("Missing from authoritative MyAccess export");
            sync(request, "SCIM_RECONCILE");
            deactivated++;
            details.add(Map.of("externalId", local.getExternalId(), "outcome", "DEACTIVATED"));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applied", apply);
        out.put("authoritativeUsers", authoritative.size());
        out.put("repaired", repaired);
        out.put("created", created);
        out.put("updated", updated);
        out.put("deactivated", deactivated);
        out.put("rejected", rejected);
        out.put("details", details);
        out.put("reconciledAt", LocalDateTime.now());
        audit("SCIM", "RECONCILE", "SUCCESS",
            "apply=" + apply + ";repaired=" + repaired + ";rejected=" + rejected.size());
        return out;
    }

    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("webhookConfigured", webhookSecret != null && !webhookSecret.isBlank());
        out.put("revocationEnabled", revocationEnabled);
        out.put("adminBffConfigured", adminBffUrl != null && !adminBffUrl.isBlank());
        out.put("readyForSync", enabled && (!revocationEnabled
            || (adminBffUrl != null && !adminBffUrl.isBlank()
                && internalServiceToken != null && !internalServiceToken.isBlank())));
        return out;
    }

    /** SCIM 2.0 ListResponse projection of local staff identities. */
    @Transactional(readOnly = true)
    public Map<String, Object> scimList(String filter) {
        requireEnabled();
        List<StaffIdentity> all = staffIdentityRepository.findAll();
        String userNameEquals = parseScimUserNameFilter(filter);
        List<Map<String, Object>> resources = new ArrayList<>();
        for (StaffIdentity staff : all) {
            if (userNameEquals != null && !userNameEquals.equalsIgnoreCase(staff.getUsername())) {
                continue;
            }
            resources.add(scimView(staff));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schemas", List.of("urn:ietf:params:scim:api:messages:2.0:ListResponse"));
        out.put("totalResults", resources.size());
        out.put("Resources", resources);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> scimGet(String externalId) {
        requireEnabled();
        StaffIdentity staff = staffIdentityRepository.findByExternalId(externalId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "SCIM user not found: " + externalId));
        return scimView(staff);
    }

    @Transactional
    public Map<String, Object> scimCreate(Map<String, Object> body) {
        requireEnabled();
        sync(scimRequest(body), "SCIM_CREATE");
        return scimView(staffIdentityRepository.findByExternalId(scimExternalId(body)).orElseThrow());
    }

    @Transactional
    public Map<String, Object> scimPatch(String externalId, Map<String, Object> body) {
        requireEnabled();
        StaffIdentity staff = staffIdentityRepository.findByExternalId(externalId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "SCIM user not found: " + externalId));
        StaffSyncRequest request = new StaffSyncRequest();
        request.setExternalId(externalId);
        request.setUsername(staff.getUsername());
        request.setActive(staff.getActive());
        request.setRoles(staffRoleMappingRepository.findByExternalId(externalId).stream()
            .map(StaffRoleMapping::getRoleKey).toList());
        Object operations = body == null ? null : body.get("Operations");
        if (operations instanceof List<?> list) {
            for (Object op : list) {
                if (!(op instanceof Map<?, ?> map)) continue;
                Object path = map.get("path");
                Object value = map.get("value");
                if (path != null && "active".equalsIgnoreCase(String.valueOf(path))) {
                    request.setActive(value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value)));
                }
                if (path != null && String.valueOf(path).toLowerCase(Locale.ROOT).contains("roles")) {
                    request.setRoles(extractRoles(value));
                }
            }
        }
        if (!Boolean.TRUE.equals(request.getActive())) {
            request.setReason("SCIM PATCH active=false");
        }
        sync(request, "SCIM_PATCH");
        return scimView(staffIdentityRepository.findByExternalId(externalId).orElseThrow());
    }

    @Transactional
    public Map<String, Object> scimDelete(String externalId) {
        requireEnabled();
        StaffIdentity staff = staffIdentityRepository.findByExternalId(externalId)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "SCIM user not found: " + externalId));
        StaffSyncRequest request = new StaffSyncRequest();
        request.setExternalId(externalId);
        request.setUsername(staff.getUsername());
        request.setActive(false);
        request.setRoles(List.of());
        request.setReason("SCIM DELETE");
        return sync(request, "SCIM_DELETE");
    }

    /** Verifies a MyAccess webhook HMAC-SHA256 signature and applies the contained staff sync. */
    @Transactional
    public Map<String, Object> handleWebhook(String rawBody, String signature, String timestamp) {
        requireEnabled();
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "MyAccess webhook secret is not configured (ce.identity.myaccess.webhook.secret)");
        }
        if (rawBody == null || rawBody.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Webhook body is required");
        }
        if (signature == null || signature.isBlank() || timestamp == null || timestamp.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Webhook signature and timestamp are required");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
            if (ts > 10_000_000_000L) ts = ts / 1000L;
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Invalid webhook timestamp");
        }
        if (Math.abs(Instant.now().getEpochSecond() - ts) > Math.max(webhookToleranceSeconds, 1)) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Webhook timestamp outside allowed window");
        }
        String expected = hmacHex(webhookSecret, timestamp.trim() + "\n" + rawBody);
        String provided = signature.trim();
        if (provided.regionMatches(true, 0, "sha256=", 0, 7)) {
            provided = provided.substring(7);
        }
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Invalid MyAccess webhook signature");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = objectMapper.readValue(rawBody, Map.class);
            String event = body.get("event") == null ? "staff.updated" : String.valueOf(body.get("event"));
            Map<String, Object> payload = body.get("staff") instanceof Map<?, ?> m
                ? castMap(m) : body;
            StaffSyncRequest request = new StaffSyncRequest();
            request.setExternalId(scimExternalId(payload));
            request.setUsername(text(payload.get("username"), text(payload.get("userName"), null)));
            request.setRoles(extractRoles(payload.get("roles")));
            Object active = payload.get("active");
            request.setActive(active instanceof Boolean b ? b : parseBoolean(active));
            request.setReason("webhook " + event);
            if (request.getExternalId() == null || request.getUsername() == null || request.getActive() == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Webhook staff payload requires id/externalId, username and active");
            }
            return sync(request, "WEBHOOK");
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid webhook payload: " + e.getMessage());
        }
    }

    private Map<String, Object> scimView(StaffIdentity staff) {
        List<String> roles = staffRoleMappingRepository.findByExternalId(staff.getExternalId()).stream()
            .map(StaffRoleMapping::getRoleKey).toList();
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:User"));
        resource.put("id", staff.getExternalId());
        resource.put("externalId", staff.getExternalId());
        resource.put("userName", staff.getUsername());
        resource.put("active", staff.getActive());
        resource.put("roles", roles.stream().map(role -> Map.of("value", role)).toList());
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("resourceType", "User");
        meta.put("lastModified", staff.getLastSyncedAt());
        meta.put("source", staff.getSource());
        resource.put("meta", meta);
        return resource;
    }

    private StaffSyncRequest scimRequest(Map<String, Object> body) {
        if (body == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "SCIM User payload is required");
        }
        StaffSyncRequest request = new StaffSyncRequest();
        request.setExternalId(scimExternalId(body));
        request.setUsername(text(body.get("userName"), text(body.get("username"), null)));
        Object active = body.get("active");
        request.setActive(active instanceof Boolean b ? b : parseBoolean(active));
        request.setRoles(extractRoles(body.get("roles")));
        return request;
    }

    @SuppressWarnings("unchecked")
    private List<String> extractRoles(Object raw) {
        if (raw == null) return List.of();
        List<String> roles = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object value = map.get("value");
                    if (value != null) roles.add(String.valueOf(value));
                } else if (item != null) {
                    roles.add(String.valueOf(item));
                }
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            for (String part : s.split(",")) {
                if (!part.isBlank()) roles.add(part.trim());
            }
        }
        return roles;
    }

    private String scimExternalId(Map<String, Object> body) {
        return trimToNull(text(body.get("externalId"), text(body.get("id"), text(body.get("userName"), null))));
    }

    private static String parseScimUserNameFilter(String filter) {
        if (filter == null || filter.isBlank()) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("(?i)userName\\s+eq\\s+\"?([^\"\\s]+)\"?").matcher(filter);
        return matcher.find() ? matcher.group(1) : null;
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "myaccess staff sync module disabled");
        }
    }

    private void audit(String subject, String action, String outcome, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit("group", "myaccess", action, "STAFF_IDENTITY", subject, outcome, detail, null);
        } catch (Exception ignored) {
            log.debug("Failed to emit MyAccess audit event: {}", ignored.getMessage());
        }
    }

    private static String hmacHex(String secret, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC SHA-256 unavailable", e);
        }
    }

    private static Boolean parseBoolean(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean b) return b;
        String s = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if (s.equals("true") || s.equals("1")) return true;
        if (s.equals("false") || s.equals("0")) return false;
        return null;
    }

    private static String text(Object value, String fallback) {
        if (value == null) return fallback;
        String trimmed = String.valueOf(value).trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }

    private List<String> normalizeRoles(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String role : raw) {
            String key = trimToNull(role);
            if (key == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff role keys must not be blank");
            }
            if (Role.fromKey(key) == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unknown local role key: " + key);
            }
            normalized.add(Role.fromKey(key).getKey());
        }
        return List.copyOf(normalized);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
