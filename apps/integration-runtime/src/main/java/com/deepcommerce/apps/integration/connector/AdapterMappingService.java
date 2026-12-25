package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Adapter mapping version governance: draft validation, maker-checker approval, activation,
 * rollback and immutable history. Mappings are scoped by tenant/Maison/provider/direction/key.
 */
@Service
@RequiredArgsConstructor
public class AdapterMappingService {

    private static final List<String> DIRECTIONS = List.of("REQUEST", "RESPONSE", "CALLBACK");
    private static final List<String> PROVIDERS = List.of(
        "OMS", "CRM", "OCP", "CARRIER", "FAPIAO", "MARKETPLACE2", "PSP", "PAYMENT", "SOCIAL", "MYACCESS");

    private final AdapterMappingVersionRepository repository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private IntegrationAuditBridge auditBridge;

    @Transactional
    public Map<String, Object> createDraft(Map<String, Object> body) {
        TransactionScope scope = requireScope();
        if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping draft body is required");
        String provider = normalizeEnum(text(body.get("provider")), PROVIDERS, "provider");
        String direction = normalizeEnum(text(body.get("direction")), DIRECTIONS, "direction");
        String key = requireText(body.get("mappingKey"), "mappingKey");
        if (key.length() > 128) throw new DcException(DcErrorCode.INVALID_REQUEST, "mappingKey too long");
        Object rawMapping = body.get("mapping");
        if (rawMapping == null) rawMapping = body.get("mappingJson");
        Map<String, Object> mapping = normalizeMapping(rawMapping);
        String json = writeJson(mapping);
        String maisonId = effectiveMaison(scope);
        List<AdapterMappingVersion> versions = repository
            .findByTenantIdAndMaisonIdAndProviderAndDirectionAndMappingKeyOrderByVersionNoDesc(
                scope.getTenantId(), maisonId, provider, direction, key);
        int nextVersion = versions.isEmpty() || versions.get(0).getVersionNo() == null
            ? 1 : versions.get(0).getVersionNo() + 1;
        AdapterMappingVersion draft = new AdapterMappingVersion();
        draft.setTenantId(scope.getTenantId());
        draft.setMaisonId(maisonId);
        draft.setProvider(provider);
        draft.setDirection(direction);
        draft.setMappingKey(key);
        draft.setVersionNo(nextVersion);
        draft.setStatus("DRAFT");
        draft.setMappingJson(json);
        draft.setChecksum(sha256(json));
        draft.setCreatedBy(actor());
        AdapterMappingVersion saved = repository.save(draft);
        audit(scope, "MAPPING_DRAFT_CREATED", provider + ":" + direction + ":" + key + ":v" + nextVersion, "SUCCESS", null);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> approve(Long id, Map<String, Object> body) {
        TransactionScope scope = requireScope();
        AdapterMappingVersion row = requireScoped(scope, id);
        if (!"DRAFT".equals(row.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only DRAFT mapping can be approved; current status " + row.getStatus());
        }
        validateMappingJson(row.getMappingJson());
        String actor = actor();
        if (row.getCreatedBy() != null && row.getCreatedBy().equalsIgnoreCase(actor)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Maker-checker required: mapping creator cannot approve the same version");
        }
        row.setStatus("APPROVED");
        row.setApprovedBy(actor);
        row.setApprovedAt(LocalDateTime.now());
        AdapterMappingVersion saved = repository.save(row);
        audit(scope, "MAPPING_APPROVED", row.getProvider() + ":" + row.getMappingKey() + ":v" + row.getVersionNo(), "SUCCESS", null);
        return view(saved);
    }

    @Transactional
    public Map<String, Object> activate(Long id) {
        TransactionScope scope = requireScope();
        AdapterMappingVersion row = requireScoped(scope, id);
        if (!"APPROVED".equals(row.getStatus()) && !"RETIRED".equals(row.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only APPROVED or RETIRED mapping can be activated; current status " + row.getStatus());
        }
        if ("RETIRED".equals(row.getStatus()) && row.getApprovedBy() == null) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Retired mapping has no approval history");
        }
        AdapterMappingVersion current = repository
            .findFirstByTenantIdAndMaisonIdAndProviderAndDirectionAndMappingKeyAndStatus(
                row.getTenantId(), row.getMaisonId(), row.getProvider(), row.getDirection(), row.getMappingKey(), "ACTIVE")
            .orElse(null);
        if (current != null && !current.getId().equals(row.getId())) {
            current.setStatus("RETIRED");
            current.setRetiredAt(LocalDateTime.now());
            repository.save(current);
        }
        row.setStatus("ACTIVE");
        row.setActivatedBy(actor());
        row.setActivatedAt(LocalDateTime.now());
        row.setRetiredAt(null);
        AdapterMappingVersion saved = repository.save(row);
        audit(scope, current == null || current.getId().equals(row.getId()) ? "MAPPING_ACTIVATED" : "MAPPING_ROLLED_BACK",
            row.getProvider() + ":" + row.getMappingKey() + ":v" + row.getVersionNo(), "SUCCESS",
            current == null ? null : "replacedVersion=" + current.getVersionNo());
        return view(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String provider, String direction, String key) {
        TransactionScope scope = requireScope();
        String providerFilter = trimUpper(provider);
        String directionFilter = trimUpper(direction);
        String keyFilter = trimToNull(key);
        return repository.findByTenantIdAndMaisonIdOrderByProviderAscDirectionAscMappingKeyAscVersionNoDesc(
                scope.getTenantId(), effectiveMaison(scope)).stream()
            .filter(r -> providerFilter == null || providerFilter.equals(r.getProvider()))
            .filter(r -> directionFilter == null || directionFilter.equals(r.getDirection()))
            .filter(r -> keyFilter == null || keyFilter.equals(r.getMappingKey()))
            .map(this::view)
            .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> active(String provider, String direction, String key) {
        TransactionScope scope = requireScope();
        String p = normalizeEnum(provider, PROVIDERS, "provider");
        String d = normalizeEnum(direction, DIRECTIONS, "direction");
        String k = requireText(key, "mappingKey");
        AdapterMappingVersion row = repository
            .findFirstByTenantIdAndMaisonIdAndProviderAndDirectionAndMappingKeyAndStatus(
                scope.getTenantId(), effectiveMaison(scope), p, d, k, "ACTIVE")
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "No active mapping for " + p + "/" + d + "/" + k));
        return view(row);
    }

    private AdapterMappingVersion requireScoped(TransactionScope scope, Long id) {
        if (id == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping id is required");
        AdapterMappingVersion row = repository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "mapping not found: " + id));
        if (!scope.getTenantId().equals(row.getTenantId())
            || !effectiveMaison(scope).equals(row.getMaisonId())) {
            throw new DcException(DcErrorCode.NOT_FOUND, "mapping not found: " + id);
        }
        return row;
    }

    private Map<String, Object> normalizeMapping(Object raw) {
        Map<String, Object> map;
        if (raw instanceof Map<?, ?> m) {
            map = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = String.valueOf(e.getKey()).trim();
                String v = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim();
                if (k.isEmpty() || k.length() > 128 || v.length() > 256) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "mapping entries require key<=128 and value<=256 characters");
                }
                map.put(k, v);
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            try {
                map = objectMapper.readValue(s, new TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "mappingJson must be valid JSON object");
            }
        } else {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping object or mappingJson is required");
        }
        if (map.isEmpty()) throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping must not be empty");
        if (map.size() > 200) throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping supports at most 200 entries");
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getKey().length() > 128) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping source key is invalid");
            }
            String value = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim();
            if (value.length() > 256) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping target value too long for " + e.getKey());
            }
        }
        return map;
    }

    private void validateMappingJson(String json) {
        try {
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            if (map.isEmpty()) throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping must not be empty");
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "stored mapping JSON is invalid");
        }
    }

    private Map<String, Object> view(AdapterMappingVersion row) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", row.getId());
        v.put("tenantId", row.getTenantId());
        v.put("maisonId", row.getMaisonId());
        v.put("provider", row.getProvider());
        v.put("direction", row.getDirection());
        v.put("mappingKey", row.getMappingKey());
        v.put("versionNo", row.getVersionNo());
        v.put("status", row.getStatus());
        v.put("mapping", parseJson(row.getMappingJson()));
        v.put("checksum", row.getChecksum());
        v.put("createdBy", row.getCreatedBy());
        v.put("approvedBy", row.getApprovedBy());
        v.put("activatedBy", row.getActivatedBy());
        v.put("createdAt", row.getCreatedAt());
        v.put("approvedAt", row.getApprovedAt());
        v.put("activatedAt", row.getActivatedAt());
        v.put("retiredAt", row.getRetiredAt());
        return v;
    }

    private void audit(TransactionScope scope, String action, String objectId, String outcome, String detail) {
        if (auditBridge == null) return;
        try {
            auditBridge.record(scope.getTenantId(), IntegrationRequestContext.getWorkspaceId(),
                actor(), action, "ADAPTER_MAPPING", objectId, outcome, null, null, detail);
        } catch (Exception ignored) {
            // audit failure must not hide mapping lifecycle outcome
        }
    }

    private Map<String, Object> parseJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "mapping could not be serialized");
        }
    }

    private TransactionScope requireScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot modify adapter mappings");
        }
        return scope;
    }

    private static String effectiveMaison(TransactionScope scope) {
        return scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
    }

    private static String normalizeEnum(String raw, List<String> allowed, String field) {
        String value = requireText(raw, field).toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                field + " must be one of " + String.join(", ", allowed));
        }
        return value;
    }

    private static String requireText(Object raw, String field) {
        String value = text(raw);
        if (value == null) throw new DcException(DcErrorCode.INVALID_REQUEST, field + " is required");
        return value;
    }

    private static String actor() {
        return VerifiedIdentityContext.get().map(VerifiedIdentity::subject).orElse("system");
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimToNull(String value) { return text(value); }

    private static String trimUpper(String value) {
        String s = text(value);
        return s == null ? null : s.toUpperCase(Locale.ROOT);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
