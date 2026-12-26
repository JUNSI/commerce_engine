package com.deepcommerce.apps.integration.masterdata;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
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
        "maison", "customer", "store", "product", "selling_entity", "merchant", "campaign", "care_ticket", "stock");
    private static final int SALES_CONTEXT_PAGE_SIZE = 20;
    private static final int MAX_SEARCH_PAGE_SIZE = 100;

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

    /**
     * Builds a bounded sales reference context (at most 20 rows per domain) so opening the
     * Sales Workspace never loads an entire external master-data projection. Full option
     * selection must use the paged domain search endpoint.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> salesContext() {
        Scope scope = requireMaisonScope();
        List<MasterDataProjection> maisonRows = boundedDomain(scope, "maison");
        List<MasterDataProjection> customerRows = boundedDomain(scope, "customer");
        List<MasterDataProjection> storeRows = boundedDomain(scope, "store");
        List<MasterDataProjection> productRows = boundedDomain(scope, "product");
        List<MasterDataProjection> sellingEntityRows = boundedDomain(scope, "selling_entity");
        List<MasterDataProjection> merchantRows = boundedDomain(scope, "merchant");
        List<MasterDataProjection> syncRows = new ArrayList<>();
        syncRows.addAll(maisonRows);
        syncRows.addAll(customerRows);
        syncRows.addAll(storeRows);
        syncRows.addAll(productRows);
        syncRows.addAll(sellingEntityRows);
        syncRows.addAll(merchantRows);

        List<Map<String, Object>> identities = new ArrayList<>();
        List<Map<String, Object>> stores = new ArrayList<>();
        List<Map<String, Object>> products = new ArrayList<>();
        List<Map<String, Object>> sellingEntities = new ArrayList<>();
        List<Map<String, Object>> merchants = new ArrayList<>();
        Map<String, Object> maisonBase = new LinkedHashMap<>();
        for (MasterDataProjection row : maisonRows) {
            maisonBase.putAll(parsePayload(row));
        }
        for (MasterDataProjection row : customerRows) identities.add(parsePayload(row));
        for (MasterDataProjection row : storeRows) stores.add(parsePayload(row));
        for (MasterDataProjection row : productRows) products.add(parsePayload(row));
        for (MasterDataProjection row : sellingEntityRows) sellingEntities.add(parsePayload(row));
        for (MasterDataProjection row : merchantRows) merchants.add(parsePayload(row));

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
        result.put("source", syntheticOnly(syncRows) ? "SYNTHETIC_SEED" : "INTEGRATION_PROJECTION");
        result.put("syntheticOnly", syntheticOnly(syncRows));
        result.put("bounded", true);
        result.put("pageSize", SALES_CONTEXT_PAGE_SIZE);
        result.put("maisons", syncRows.isEmpty() ? List.of() : List.of(maison));
        result.put("products", products);
        result.put("sync", syncSummary(syncRows));
        return result;
    }

    private List<MasterDataProjection> boundedDomain(Scope scope, String domain) {
        return repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(
            scope.tenantId(), scope.maisonId(), domain);
    }

    private boolean syntheticOnly(List<MasterDataProjection> rows) {
        for (MasterDataProjection row : rows) {
            if (row.getSourceSystem() != null && row.getSourceSystem().toUpperCase(Locale.ROOT).contains("SYNTHETIC")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Projection sync overview for the Integration Center (read-only). Reports only what
     * exists in the projection table; empty/not-synced domains are explicit, never fabricated.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> status() {
        Scope scope = requireMaisonScope();
        List<MasterDataProjection> rows =
            repository.findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc(scope.tenantId(), scope.maisonId());
        Map<String, List<MasterDataProjection>> byDomain = new LinkedHashMap<>();
        for (MasterDataProjection row : rows) {
            byDomain.computeIfAbsent(row.getDomain(), k -> new ArrayList<>()).add(row);
        }
        List<Map<String, Object>> domains = new ArrayList<>();
        java.util.Set<String> allSources = new LinkedHashSet<>();
        LocalDateTime lastSyncedAt = null;
        for (Map.Entry<String, List<MasterDataProjection>> entry : byDomain.entrySet()) {
            Map<String, Object> sync = syncSummary(entry.getValue());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("domain", entry.getKey());
            item.put("itemCount", entry.getValue().size());
            item.put("status", sync.get("status"));
            item.put("stale", sync.get("stale"));
            item.put("sources", sync.get("sources"));
            item.put("lastSyncedAt", sync.get("lastSyncedAt"));
            item.put("synthetic", syntheticOnly(entry.getValue()));
            domains.add(item);
            for (MasterDataProjection row : entry.getValue()) {
                if (row.getSourceSystem() != null && !row.getSourceSystem().isBlank()) {
                    allSources.add(row.getSourceSystem());
                }
                if (row.getSyncedAt() != null && (lastSyncedAt == null || row.getSyncedAt().isAfter(lastSyncedAt))) {
                    lastSyncedAt = row.getSyncedAt();
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenantId", scope.tenantId());
        result.put("maisonId", scope.maisonId());
        result.put("status", rows.isEmpty() ? "NOT_SYNCED" : (syntheticOnly(rows) ? "SYNTHETIC_ONLY" : "SYNCED"));
        result.put("totalRecords", rows.size());
        result.put("sources", new ArrayList<>(allSources));
        result.put("lastSyncedAt", lastSyncedAt);
        result.put("domains", domains);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> domain(String domain) {
        return domain(domain, null, null, 0, 0);
    }

    /**
     * Domain projection read. When {@code size > 0} the query is executed as a bounded,
     * server-filtered page (q matches sourceId/payload JSON, channel matches store/channel
     * payload metadata). When {@code size <= 0} the legacy full-list contract is preserved
     * for internal admin projection consumers.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> domain(String domain, String q, String channel, int page, int size) {
        Scope scope = requireMaisonScope();
        String normalized = normalizeDomain(domain);
        if (!ALLOWED_DOMAINS.contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported master-data domain: " + domain);
        }
        boolean paged = size > 0;
        List<MasterDataProjection> rows;
        long total;
        int safePage = Math.max(page, 0);
        int safeSize = paged ? Math.min(size, MAX_SEARCH_PAGE_SIZE) : 0;
        boolean hasNext = false;
        if (paged) {
            String trimmedQ = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
            String qPattern = trimmedQ == null ? null : "%" + trimmedQ + "%";
            String trimmedChannel = channel == null || channel.isBlank() ? null : channel.trim().toLowerCase(Locale.ROOT);
            String channelPattern = trimmedChannel == null ? null : "%\"channel\":\"" + trimmedChannel + "\"%";
            String channelPatternSpaced = trimmedChannel == null ? null : "%\"channel\": \"" + trimmedChannel + "\"%";
            Page<MasterDataProjection> result = repository.searchDomain(
                scope.tenantId(), scope.maisonId(), normalized, qPattern, channelPattern, channelPatternSpaced,
                PageRequest.of(safePage, safeSize));
            rows = result.getContent();
            total = result.getTotalElements();
            hasNext = result.hasNext();
        } else {
            rows = repository.findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc(
                scope.tenantId(), scope.maisonId(), normalized);
            total = rows.size();
        }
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
        result.put("source", syntheticOnly(rows) ? "SYNTHETIC_SEED" : "INTEGRATION_PROJECTION");
        if (paged) {
            result.put("total", total);
            result.put("page", safePage);
            result.put("size", safeSize);
            result.put("hasNext", hasNext);
        }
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
