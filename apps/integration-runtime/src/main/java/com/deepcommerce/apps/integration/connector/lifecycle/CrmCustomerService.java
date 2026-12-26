package com.deepcommerce.apps.integration.connector.lifecycle;

import com.deepcommerce.apps.integration.connector.spoke.SpokeHttpTransport;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * B-06 CRM customer 360 projection: CRM is authoritative for identity/profile/consent;
 * CE keeps a tenant/Maison scoped projection with masked PII, source/version/sync time
 * and stale/failure markers. Upstream failures keep the last valid projection.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrmCustomerService {

    private final CustomerProjectionRepository repository;
    private final SpokeHttpTransport transport;
    private final ObjectMapper objectMapper;

    public Map<String, Object> refresh(String customerId) {
        TransactionScope scope = requireCommercialScope();
        String id = requireText(customerId, "customerId");
        String maisonId = effectiveMaison(scope);
        CustomerProjection projection = repository
            .findByTenantIdAndMaisonIdAndCustomerId(scope.getTenantId(), maisonId, id)
            .orElseGet(CustomerProjection::new);
        boolean isNew = projection.getId() == null;
        if (isNew) {
            projection.setTenantId(scope.getTenantId());
            projection.setMaisonId(maisonId);
            projection.setCustomerId(id);
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        try {
            Map<String, Object> response = transport.call("crm", "GET", "/customers/" + encode(id), null, headers, null);
            if (response.containsKey("verified") && Boolean.FALSE.equals(response.get("verified"))) {
                throw new DcException(DcErrorCode.NOT_FOUND, "Customer not found in CRM: " + id);
            }
            projection.setCrmIdentityId(firstNonBlank(text(response.get("identityId")),
                text(response.get("crmIdentityId")), projection.getCrmIdentityId()));
            projection.setDisplayName(text(response.get("displayName")));
            projection.setTier(text(response.get("tier")));
            projection.setPhoneMasked(maskPhone(text(response.get("phone"))));
            projection.setEmailMasked(maskEmail(text(response.get("email"))));
            projection.setConsentStatus(firstNonBlank(text(response.get("consentStatus")),
                text(response.get("consent")), projection.getConsentStatus()));
            Object consent = response.get("consent");
            if (consent != null) {
                try { projection.setConsentJson(objectMapper.writeValueAsString(consent)); }
                catch (Exception ignored) { /* keep previous consent payload */ }
            }
            projection.setSourceSystem(text(response.get("sourceSystem")) == null ? "CRM" : text(response.get("sourceSystem")));
            projection.setEntityVersion(firstNonBlank(text(response.get("version")), text(response.get("identityVersion"))));
            projection.setSyncedAt(LocalDateTime.now());
            projection.setStale(false);
            projection.setLastError(null);
            CustomerProjection saved = repository.save(projection);
            return view(saved, "LIVE_REFRESH");
        } catch (DcException e) {
            if (!isNew) {
                projection.setStale(true);
                projection.setLastError(truncate(e.getMessage(), 500));
                repository.save(projection);
            }
            throw e;
        } catch (RuntimeException e) {
            if (!isNew) {
                projection.setStale(true);
                projection.setLastError(truncate(e.getMessage(), 500));
                repository.save(projection);
            }
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "CRM customer refresh failed: " + e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> get360(String customerId, boolean refresh) {
        TransactionScope scope = requireCommercialScope();
        String id = requireText(customerId, "customerId");
        String maisonId = effectiveMaison(scope);
        if (refresh) return refresh(id);
        CustomerProjection projection = repository
            .findByTenantIdAndMaisonIdAndCustomerId(scope.getTenantId(), maisonId, id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Customer projection not found; refresh from CRM first: " + id));
        return view(projection, "PROJECTION");
    }

    public Map<String, Object> syncConsent(String customerId, Map<String, Object> body) {
        TransactionScope scope = requireCommercialScope();
        String id = requireText(customerId, "customerId");
        String consentStatus = firstNonBlank(body == null ? null : text(body.get("status")),
            body == null ? null : text(body.get("consentStatus")));
        if (consentStatus == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "consent status is required");
        }
        String normalized = consentStatus.trim().toUpperCase(Locale.ROOT);
        if (!List.of("GRANTED", "WITHDRAWN").contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "consent status must be GRANTED or WITHDRAWN");
        }
        String purpose = firstNonBlank(body == null ? null : text(body.get("purpose")), "NOTIFICATION");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("customerId", id);
        payload.put("status", normalized);
        payload.put("purpose", purpose);
        payload.put("tenantId", scope.getTenantId());
        if (body != null) {
            if (body.get("channel") != null) payload.put("channel", body.get("channel"));
            if (body.get("evidence") != null) payload.put("evidence", body.get("evidence"));
            if (body.get("policyVersion") != null) payload.put("policyVersion", body.get("policyVersion"));
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        try {
            Map<String, Object> response = transport.call("crm", "POST",
                "/customers/" + encode(id) + "/consent", payload, headers,
                "crm-consent:" + id + ":" + normalized + ":" + purpose);
            String maisonId = effectiveMaison(scope);
            CustomerProjection projection = repository
                .findByTenantIdAndMaisonIdAndCustomerId(scope.getTenantId(), maisonId, id)
                .orElseGet(CustomerProjection::new);
            if (projection.getId() == null) {
                projection.setTenantId(scope.getTenantId());
                projection.setMaisonId(maisonId);
                projection.setCustomerId(id);
                projection.setSourceSystem("CE_CONSENT_SYNC");
                projection.setSyncedAt(LocalDateTime.now());
            }
            projection.setConsentStatus(normalized);
            try {
                projection.setConsentJson(objectMapper.writeValueAsString(Map.of(
                    "status", normalized, "purpose", purpose, "syncedAt", LocalDateTime.now().toString())));
            } catch (Exception ignored) { /* best effort */ }
            projection.setLastError(null);
            projection.setStale(false);
            repository.save(projection);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("customerId", id);
            out.put("consentStatus", normalized);
            out.put("purpose", purpose);
            out.put("propagatedTo", "CRM");
            out.put("acknowledged", !Boolean.FALSE.equals(response.get("acknowledged")));
            out.put("syncedAt", LocalDateTime.now());
            out.put("traceId", TraceContext.getTraceId().orElse(null));
            return out;
        } catch (DcException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "CRM consent sync failed: " + e.getClass().getSimpleName());
        }
    }

    private Map<String, Object> view(CustomerProjection p, String projectionSource) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", p.getId());
        v.put("tenantId", p.getTenantId());
        v.put("maisonId", p.getMaisonId());
        v.put("customerId", p.getCustomerId());
        v.put("crmIdentityId", p.getCrmIdentityId());
        v.put("displayName", p.getDisplayName());
        v.put("tier", p.getTier());
        v.put("phoneMasked", p.getPhoneMasked());
        v.put("emailMasked", p.getEmailMasked());
        v.put("consentStatus", p.getConsentStatus());
        v.put("consent", readConsent(p.getConsentJson()));
        v.put("sourceSystem", p.getSourceSystem());
        v.put("version", p.getEntityVersion());
        v.put("syncedAt", p.getSyncedAt());
        v.put("stale", Boolean.TRUE.equals(p.getStale()));
        v.put("lastError", p.getLastError());
        v.put("updatedAt", p.getUpdatedAt());
        v.put("projectionSource", projectionSource);
        return v;
    }

    private Object readConsent(String json) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, Object.class); }
        catch (Exception e) { return null; }
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot access customer projections");
        }
        return scope;
    }

    private static String effectiveMaison(TransactionScope scope) {
        return scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String p = phone.trim();
        if (p.length() <= 4) return "****";
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    private static String maskEmail(String email) {
        if (email == null || email.isBlank()) return null;
        String e = email.trim();
        int at = e.indexOf('@');
        if (at <= 1) return "***" + (at >= 0 ? e.substring(at) : "");
        return e.charAt(0) + "***" + e.substring(at);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        }
        return value.trim();
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
