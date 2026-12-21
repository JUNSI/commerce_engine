package com.deepcommerce.apps.integration.masterdata;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only access to external master-data projections. This service never writes to the
 * projection table and never fabricates values when the upstream sync has not delivered data.
 */
@Service
@RequiredArgsConstructor
public class MasterDataProjectionService {

    private static final Set<String> ALLOWED_DOMAINS = Set.of(
        "maison", "customer", "store", "product", "selling_entity", "merchant", "campaign", "care_ticket");

    private static String normalizeDomain(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "products", "catalog" -> "product";
            case "customers" -> "customer";
            case "stores", "boutiques" -> "store";
            case "selling-entities", "sellingentities" -> "selling_entity";
            case "merchants" -> "merchant";
            case "campaigns" -> "campaign";
            case "care-tickets", "caretickets", "tickets" -> "care_ticket";
            default -> value;
        };
    }

    private final MasterDataProjectionRepository repository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> salesContext() {
        Scope scope = requireMaisonScope();
        List<MasterDataProjection> rows =
            repository.findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc(scope.tenantId(), scope.maisonId());
        List<Map<String, Object>> identities = new ArrayList<>();
        List<Map<String, Object>> stores = new ArrayList<>();
        List<Map<String, Object>> products = new ArrayList<>();
        List<Map<String, Object>> sellingEntities = new ArrayList<>();
        List<Map<String, Object>> merchants = new ArrayList<>();
        Map<String, Object> maisonBase = new LinkedHashMap<>();
        boolean syntheticOnly = false;
        for (MasterDataProjection row : rows) {
            Map<String, Object> payload = parsePayload(row);
            if (row.getSourceSystem() != null && row.getSourceSystem().toUpperCase(Locale.ROOT).contains("SYNTHETIC")) {
                syntheticOnly = true;
            }
            switch (row.getDomain()) {
                case "maison" -> maisonBase.putAll(payload);
                case "customer" -> identities.add(payload);
                case "store" -> stores.add(payload);
                case "product" -> products.add(payload);
                case "selling_entity" -> sellingEntities.add(payload);
                case "merchant" -> merchants.add(payload);
                default -> { /* sales-context ignores non-sales domains */ }
            }
        }
        Map<String, Object> maison = new LinkedHashMap<>(maisonBase);
        if (!maison.containsKey("tenantId")) maison.put("tenantId", scope.tenantId());
        if (!maison.containsKey("maisonId")) maison.put("maisonId", scope.maisonId());
        maison.put("identities", identities);
        maison.put("stores", stores);
        maison.put("products", products);
        maison.put("sellingEntities", sellingEntities);
        maison.put("merchants", merchants);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("seedVersion", "projection-v1");
        result.put("source", syntheticOnly ? "SYNTHETIC_SEED" : "INTEGRATION_PROJECTION");
        result.put("syntheticOnly", syntheticOnly);
        result.put("maisons", rows.isEmpty() ? List.of() : List.of(maison));
        result.put("products", products);
        result.put("sync", syncSummary(rows));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> domain(String domain) {
        Scope scope = requireMaisonScope();
        String normalized = normalizeDomain(domain);
        if (!ALLOWED_DOMAINS.contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported master-data domain: " + domain);
        }
        List<MasterDataProjection> rows =
            repository.findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(scope.tenantId(), scope.maisonId(), normalized);
        List<Map<String, Object>> items = new ArrayList<>();
        for (MasterDataProjection row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sourceSystem", row.getSourceSystem());
            item.put("sourceId", row.getSourceId());
            item.put("version", row.getEntityVersion());
            item.put("syncedAt", row.getSyncedAt());
            item.put("syncStatus", row.getSyncStatus());
            item.put("payload", parsePayload(row));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("domain", normalized);
        result.put("tenantId", scope.tenantId());
        result.put("maisonId", scope.maisonId());
        result.put("items", items);
        result.put("sync", syncSummary(rows));
        return result;
    }

    private Scope requireMaisonScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId().trim())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot read Maison commercial master-data projections");
        }
        String maison = scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
        return new Scope(scope.getTenantId().trim(), maison.trim());
    }

    private Map<String, Object> parsePayload(MasterDataProjection row) {
        try {
            JsonNode node = objectMapper.readTree(row.getPayloadJson());
            if (node == null || !node.isObject()) {
                return new LinkedHashMap<>();
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = objectMapper.convertValue(node, LinkedHashMap.class);
            return map;
        } catch (Exception e) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("_invalidPayload", true);
            return fallback;
        }
    }

    private Map<String, Object> syncSummary(List<MasterDataProjection> rows) {
        Set<String> sources = new LinkedHashSet<>();
        boolean stale = false;
        boolean failed = false;
        LocalDateTime lastSyncedAt = null;
        for (MasterDataProjection row : rows) {
            if (row.getSourceSystem() != null && !row.getSourceSystem().isBlank()) {
                sources.add(row.getSourceSystem());
            }
            String status = row.getSyncStatus() == null ? "" : row.getSyncStatus().toUpperCase(Locale.ROOT);
            if ("STALE".equals(status) || "EXPIRED".equals(status)) stale = true;
            if ("FAILED".equals(status) || "PENDING".equals(status)) failed = true;
            if (row.getSyncedAt() != null && (lastSyncedAt == null || row.getSyncedAt().isAfter(lastSyncedAt))) {
                lastSyncedAt = row.getSyncedAt();
            }
        }
        String status = rows.isEmpty() ? "NOT_SYNCED" : (failed ? "STALE" : (stale ? "STALE" : "SYNCED"));
        Map<String, Object> sync = new LinkedHashMap<>();
        sync.put("status", status);
        sync.put("stale", stale || failed);
        sync.put("itemCount", rows.size());
        sync.put("sources", List.copyOf(sources));
        sync.put("lastSyncedAt", lastSyncedAt);
        return sync;
    }

    private record Scope(String tenantId, String maisonId) {
    }
}
