package com.deepcommerce.apps.integration.connector.mirror;

import com.deepcommerce.apps.integration.connector.spoke.SpokeHttpTransport;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * B-08 read-only marketplace after-sales/return/refund/settlement mirror. Data is stored
 * per tenant/Maison with version guard and stale markers; CE never writes back to the
 * marketplace. Settlement discrepancies are surfaced for reconciliation work items.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MarketplaceMirrorService {

    private final MarketplaceMirrorRecordRepository repository;
    private final SpokeHttpTransport transport;
    private final ObjectMapper objectMapper;

    public Map<String, Object> sync() {
        TransactionScope scope = requireCommercialScope();
        String maisonId = effectiveMaison(scope);
        int afterSales = 0;
        int settlements = 0;
        int skipped = 0;
        try {
            Map<String, Object> asResponse = transport.call("marketplace2", "GET", "/after-sales", null,
                headers(scope), null);
            List<Map<String, Object>> asItems = listOf(asResponse, "items");
            for (Map<String, Object> item : asItems) {
                if (upsert(scope, maisonId, "AFTER_SALE", item)) afterSales++; else skipped++;
            }
            Map<String, Object> settleResponse = transport.call("marketplace2", "GET", "/settlements", null,
                headers(scope), null);
            List<Map<String, Object>> settleItems = listOf(settleResponse, "items");
            for (Map<String, Object> item : settleItems) {
                if (upsert(scope, maisonId, "SETTLEMENT", item)) settlements++; else skipped++;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "SUCCESS");
            out.put("readOnly", true);
            out.put("afterSalesSynced", afterSales);
            out.put("settlementsSynced", settlements);
            out.put("skippedOlderVersions", skipped);
            out.put("total", afterSales + settlements + skipped);
            out.put("discrepancyCount", discrepancies().size());
            out.put("lastSyncedAt", LocalDateTime.now());
            return out;
        } catch (DcException e) {
            markStale(scope.getTenantId(), maisonId, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            markStale(scope.getTenantId(), maisonId, e.getMessage());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Marketplace mirror sync failed: " + e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> list(String recordType, boolean staleOnly) {
        TransactionScope scope = requireCommercialScope();
        String maisonId = effectiveMaison(scope);
        List<MarketplaceMirrorRecord> rows = recordType == null || recordType.isBlank()
            ? repository.findByTenantIdAndMaisonIdOrderByUpdatedAtDesc(scope.getTenantId(), maisonId)
            : repository.findByTenantIdAndMaisonIdAndRecordTypeOrderByUpdatedAtDesc(
                scope.getTenantId(), maisonId, recordType.trim().toUpperCase(Locale.ROOT));
        List<Map<String, Object>> views = rows.stream()
            .filter(r -> !staleOnly || Boolean.TRUE.equals(r.getStale()))
            .map(this::view).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("readOnly", true);
        out.put("data", views);
        out.put("total", views.size());
        return out;
    }

    public List<Map<String, Object>> discrepancies() {
        TransactionScope scope = requireCommercialScope();
        String maisonId = effectiveMaison(scope);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MarketplaceMirrorRecord record : repository
            .findByTenantIdAndMaisonIdAndRecordTypeOrderByUpdatedAtDesc(
                scope.getTenantId(), maisonId, "SETTLEMENT")) {
            Map<String, Object> payload = parse(record.getPayloadJson());
            Object expected = payload.get("expectedSettlementAmount");
            Object actual = payload.get("actualSettlementAmount");
            boolean mismatch = false;
            if (expected instanceof Number e && actual instanceof Number a) {
                mismatch = e.doubleValue() != a.doubleValue();
            } else if (Boolean.TRUE.equals(payload.get("discrepancy"))) {
                mismatch = true;
            }
            if (mismatch) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("recordType", "SETTLEMENT");
                row.put("externalId", record.getExternalId());
                row.put("orderNo", record.getOrderNo());
                row.put("channel", record.getChannel());
                row.put("status", record.getStatus());
                row.put("expectedSettlementAmount", expected);
                row.put("actualSettlementAmount", actual);
                row.put("discrepancyType", "SETTLEMENT_AMOUNT_MISMATCH");
                row.put("payload", payload);
                out.add(row);
            }
        }
        return out;
    }

    private boolean upsert(TransactionScope scope, String maisonId, String recordType, Map<String, Object> item) {
        String externalId = firstNonBlank(text(item.get("externalId")), text(item.get("id")),
            text(item.get("orderNo")));
        if (externalId == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Marketplace mirror item missing externalId for " + recordType);
        }
        String version = firstNonBlank(text(item.get("version")), text(item.get("entityVersion")));
        MarketplaceMirrorRecord existing = repository
            .findByTenantIdAndMaisonIdAndRecordTypeAndExternalId(
                scope.getTenantId(), maisonId, recordType, externalId).orElse(null);
        if (existing != null && compareVersions(version, existing.getEntityVersion()) <= 0) {
            return false;
        }
        MarketplaceMirrorRecord record = existing == null ? new MarketplaceMirrorRecord() : existing;
        record.setTenantId(scope.getTenantId());
        record.setMaisonId(maisonId);
        record.setRecordType(recordType);
        record.setExternalId(externalId);
        record.setOrderNo(firstNonBlank(text(item.get("orderNo")), record.getOrderNo()));
        record.setChannel(firstNonBlank(text(item.get("channel")), "marketplace2"));
        record.setStatus(firstNonBlank(text(item.get("status")), record.getStatus()));
        record.setEntityVersion(version);
        try {
            record.setPayloadJson(objectMapper.writeValueAsString(item));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Marketplace mirror payload not serializable");
        }
        record.setStale(false);
        record.setLastError(null);
        record.setSyncedAt(LocalDateTime.now());
        repository.save(record);
        return true;
    }

    private void markStale(String tenantId, String maisonId, String error) {
        for (MarketplaceMirrorRecord record : repository.findByTenantIdAndMaisonIdOrderByUpdatedAtDesc(tenantId, maisonId)) {
            record.setStale(true);
            record.setLastError(truncate(error, 500));
            repository.save(record);
        }
    }

    private List<Map<String, Object>> listOf(Map<String, Object> response, String key) {
        Object raw = response == null ? null : response.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Marketplace mirror response is missing " + key + " array");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Marketplace mirror item is not an object");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            map.forEach((k, v) -> row.put(String.valueOf(k), v));
            out.add(row);
        }
        return out;
    }

    private Map<String, Object> view(MarketplaceMirrorRecord r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("recordType", r.getRecordType());
        v.put("externalId", r.getExternalId());
        v.put("orderNo", r.getOrderNo());
        v.put("channel", r.getChannel());
        v.put("status", r.getStatus());
        v.put("version", r.getEntityVersion());
        v.put("payload", parse(r.getPayloadJson()));
        v.put("stale", Boolean.TRUE.equals(r.getStale()));
        v.put("lastError", r.getLastError());
        v.put("syncedAt", r.getSyncedAt());
        v.put("updatedAt", r.getUpdatedAt());
        v.put("readOnly", true);
        return v;
    }

    private Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node.isObject()) {
                Map<String, Object> out = new LinkedHashMap<>();
                node.fields().forEachRemaining(e -> out.put(e.getKey(),
                    objectMapper.convertValue(e.getValue(), Object.class)));
                return out;
            }
        } catch (Exception ignored) { /* fall through */ }
        return Map.of();
    }

    private Map<String, String> headers(TransactionScope scope) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        return headers;
    }

    private TransactionScope requireCommercialScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot access marketplace mirror");
        }
        return scope;
    }

    private static String effectiveMaison(TransactionScope scope) {
        return scope.getMaisonId() == null || scope.getMaisonId().isBlank()
            ? scope.getTenantId() : scope.getMaisonId();
    }

    private static int compareVersions(String incoming, String existing) {
        if (incoming == null || existing == null) return 0;
        Long in = numeric(incoming);
        Long ex = numeric(existing);
        if (in != null && ex != null) return Long.compare(in, ex);
        return incoming.compareTo(existing);
    }

    private static Long numeric(String v) {
        String digits = v.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        try { return Long.parseLong(digits); } catch (NumberFormatException e) { return null; }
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

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
