package com.deepcommerce.apps.integration.sync;

import com.deepcommerce.apps.integration.connector.spoke.InternalServiceTokenIssuer;
import com.deepcommerce.apps.integration.connector.lifecycle.SyncConflict;
import com.deepcommerce.apps.integration.connector.lifecycle.SyncConflictRepository;
import com.deepcommerce.apps.integration.connector.InventorySellableProjection;
import com.deepcommerce.apps.integration.connector.InventorySellableProjectionRepository;
import com.deepcommerce.apps.integration.connector.spoke.SpokeHttpTransport;
import com.deepcommerce.apps.integration.masterdata.MasterDataProjection;
import com.deepcommerce.apps.integration.masterdata.MasterDataProjectionRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Incremental sync workers for OCP/BTQ master-data projections and Marketplace read-only
 * orders. Feature-flagged off by default; each run persists a truthful checkpoint
 * (SUCCESS/FAILED with cursor/error/stale-before), uses bounded pagination and fails
 * closed on upstream errors. Marketplace orders are forwarded to commerce-runtime's
 * read-only sync endpoint using a short-lived service JWT.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationSyncService {

    private static final List<String> DEFAULT_OCP_DOMAINS = List.of(
        "product", "store", "customer", "selling_entity", "merchant", "stock");
    private static final int MAX_PAGES = 20;
    private static final long STALE_HOURS = 24;

    private final SpokeHttpTransport transport;
    private final MasterDataProjectionRepository projectionRepository;
    private final IntegrationSyncCheckpointRepository checkpointRepository;
    private final SyncConflictRepository conflictRepository;
    private final InternalServiceTokenIssuer tokenIssuer;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private InventorySellableProjectionRepository inventoryProjectionRepository;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .build();

    @Value("${ce.integrations.sync.ocp.enabled:false}")
    private boolean ocpEnabled;

    @Value("${ce.integrations.sync.marketplace2.enabled:false}")
    private boolean marketplaceEnabled;

    @Value("${ce.integrations.sync.oms-inventory.enabled:false}")
    private boolean omsInventoryEnabled;

    @Value("${ce.integrations.oms.projection-ttl-seconds:300}")
    private long omsProjectionTtlSeconds;

    @Value("${ce.integrations.sync.scheduler.enabled:false}")
    private boolean schedulerEnabled;

    @Value("${ce.integrations.sync.scheduler.tenant-id:}")
    private String schedulerTenantId;

    @Value("${ce.integrations.sync.scheduler.maison-id:}")
    private String schedulerMaisonId;

    @Value("${ce.commerce.url:}")
    private String commerceUrl;

    public Map<String, Object> runOcpSync(TransactionScope scope, Map<String, Object> body) {
        requireEnabled("ocp", ocpEnabled);
        requireCommercialScope(scope);
        List<String> domains = resolveDomains(body);
        List<String> headers = List.of();
        Map<String, Object> summary = new LinkedHashMap<>();
        int totalItems = 0;
        int staleMarked = 0;
        int conflicts = 0;
        String lastCursor = null;
        String staleBefore = null;
        String mode = resolveMode(body);
        try {
            for (String domain : domains) {
                String cursor = body != null && body.get("cursor") != null
                    ? String.valueOf(body.get("cursor")) : null;
                if ("full".equals(mode) || "backfill".equals(mode) || "replay".equals(mode)) {
                    cursor = body != null && body.get("cursor") != null ? String.valueOf(body.get("cursor")) : null;
                }
                DomainResult result = syncDomain(scope, domain, cursor);
                totalItems += result.items();
                staleMarked += result.staleMarked();
                conflicts += result.conflicts();
                if (result.nextCursor() != null) lastCursor = result.nextCursor();
                if (result.staleBefore() != null) staleBefore = result.staleBefore();
                summary.put(domain, result.items());
            }
            IntegrationSyncCheckpoint checkpoint = saveCheckpoint(scope, "ocp", lastCursor,
                "SUCCESS", null, (long) totalItems, staleBefore);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("syncKey", "ocp");
            out.put("status", "SUCCESS");
            out.put("sourceSystem", "OCP_BTQ");
            out.put("domains", domains);
            out.put("itemsSynced", totalItems);
            out.put("staleMarked", staleMarked);
            out.put("conflicts", conflicts);
            out.put("mode", mode);
            out.put("cursor", checkpoint.getCursor());
            out.put("staleBefore", checkpoint.getStaleBefore());
            out.put("lastSyncedAt", checkpoint.getLastSyncedAt());
            out.put("domainCounts", summary);
            return out;
        } catch (RuntimeException e) {
            saveCheckpoint(scope, "ocp", null, "FAILED", truncate(e.getMessage(), 500), (long) totalItems, staleBefore);
            throw e;
        }
    }

    private DomainResult syncDomain(TransactionScope scope, String domain, String initialCursor) {
        String cursor = initialCursor;
        int items = 0;
        int staleMarked = 0;
        int conflicts = 0;
        String staleBefore = null;
        int pages = 0;
        while (pages < MAX_PAGES) {
            pages++;
            StringBuilder path = new StringBuilder("/feed?domain=").append(encode(domain));
            if (cursor != null && !cursor.isBlank() && !"null".equals(cursor)) {
                path.append("&cursor=").append(encode(cursor));
            }
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            Map<String, Object> response = transport.call("ocp", "GET", path.toString(), null, headers, null);
            Object rawItems = response.get("items");
            if (!(rawItems instanceof List<?> list)) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OCP feed response is missing items array for domain " + domain);
            }
            // Validate the whole page before writing any item so an invalid feed preserves the last valid version.
            List<Map<String, Object>> pageItems = new ArrayList<>();
            for (Object raw : list) {
                if (!(raw instanceof Map<?, ?> map)) {
                    throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                        "OCP feed item is not an object for domain " + domain);
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> item = (Map<String, Object>) map;
                validateFeedItem(domain, item);
                pageItems.add(item);
            }
            for (Map<String, Object> item : pageItems) {
                if (upsertProjection(scope, domain, item)) conflicts++;
                items++;
            }
            Object removed = response.get("removedSourceIds");
            if (removed instanceof List<?> removedIds) {
                for (Object rawId : removedIds) {
                    if (rawId != null) {
                        staleMarked += markStale(scope, domain, String.valueOf(rawId));
                    }
                }
            }
            if (response.get("snapshotAt") != null) staleBefore = String.valueOf(response.get("snapshotAt"));
            boolean hasMore = Boolean.TRUE.equals(response.get("hasMore"));
            String nextCursor = response.get("nextCursor") == null ? null : String.valueOf(response.get("nextCursor"));
            if (!hasMore || nextCursor == null || nextCursor.isBlank() || nextCursor.equals(cursor)) {
                cursor = nextCursor == null || nextCursor.isBlank() ? cursor : nextCursor;
                break;
            }
            cursor = nextCursor;
        }
        return new DomainResult(items, staleMarked, conflicts, cursor, staleBefore);
    }

    private void validateFeedItem(String domain, Map<String, Object> item) {
        String sourceId = item.get("sourceId") == null ? null : String.valueOf(item.get("sourceId")).trim();
        if (sourceId == null || sourceId.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OCP feed item missing sourceId for domain " + domain);
        }
        if (sourceId.length() > 255) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OCP feed sourceId exceeds 255 characters for domain " + domain);
        }
        Object version = item.get("version");
        if (version == null || String.valueOf(version).isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OCP feed item missing version for " + sourceId);
        }
    }

    /** Returns true when the incoming item was older and skipped as a conflict. */
    private boolean upsertProjection(TransactionScope scope, String domain, Map<String, Object> item) {
        String sourceId = String.valueOf(item.get("sourceId")).trim();
        String itemDomain = item.get("domain") == null ? domain : String.valueOf(item.get("domain")).trim().toLowerCase(Locale.ROOT);
        Object payload = item.get("payload") == null ? item : item.get("payload");
        if (payload == null || (payload instanceof Map<?, ?> map && map.isEmpty())) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OCP feed payload is missing for " + sourceId);
        }
        String payloadJson;
        try {
            payloadJson = payload instanceof String s ? s : objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "OCP feed payload is not serializable");
        }
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        String incomingVersion = item.get("version") == null ? null : String.valueOf(item.get("version")).trim();
        MasterDataProjection projection = projectionRepository
            .findByTenantIdAndMaisonIdAndDomainAndSourceId(scope.getTenantId(), maisonId, itemDomain, sourceId)
            .orElse(null);
        if (projection != null && compareVersions(incomingVersion, projection.getEntityVersion()) < 0) {
            SyncConflict conflict = new SyncConflict();
            conflict.setTenantId(scope.getTenantId());
            conflict.setMaisonId(maisonId);
            conflict.setDomain(itemDomain);
            conflict.setSourceId(sourceId);
            conflict.setExistingVersion(projection.getEntityVersion());
            conflict.setIncomingVersion(incomingVersion);
            conflict.setResolution("KEPT_EXISTING_OLDER_INCOMING");
            conflictRepository.save(conflict);
            log.warn("OCP sync ignored older version for {}/{}: existing={} incoming={}",
                itemDomain, sourceId, projection.getEntityVersion(), incomingVersion);
            return true;
        }
        if (projection == null) projection = new MasterDataProjection();
        projection.setTenantId(scope.getTenantId());
        projection.setMaisonId(maisonId);
        projection.setDomain(itemDomain);
        projection.setSourceSystem("OCP_BTQ");
        projection.setSourceId(sourceId);
        projection.setEntityVersion(incomingVersion);
        projection.setPayloadJson(payloadJson);
        projection.setSyncStatus("SYNCED");
        projection.setSyncedAt(LocalDateTime.now());
        projectionRepository.save(projection);
        return false;
    }

    private static int compareVersions(String incoming, String existing) {
        if (incoming == null || existing == null) return 0;
        Long in = numericVersion(incoming);
        Long ex = numericVersion(existing);
        if (in != null && ex != null) return Long.compare(in, ex);
        return incoming.compareTo(existing);
    }

    private static Long numericVersion(String version) {
        if (version == null) return null;
        String digits = version.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        try { return Long.parseLong(digits); } catch (NumberFormatException e) { return null; }
    }

    private static String resolveMode(Map<String, Object> body) {
        if (body == null || body.get("mode") == null) return "incremental";
        String mode = String.valueOf(body.get("mode")).trim().toLowerCase(Locale.ROOT);
        return List.of("incremental", "full", "backfill", "replay").contains(mode) ? mode : "incremental";
    }

    public Map<String, Object> runOmsInventorySync(TransactionScope scope, Map<String, Object> body) {
        requireEnabled("oms-inventory", omsInventoryEnabled);
        requireCommercialScope(scope);
        if (inventoryProjectionRepository == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Inventory projection repository is unavailable");
        }
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        IntegrationSyncCheckpoint existingCheckpoint = checkpointRepository
            .findByTenantIdAndMaisonIdAndSyncKey(scope.getTenantId(), maisonId, "oms-inventory").orElse(null);
        String since = body != null && body.get("since") != null ? String.valueOf(body.get("since")).trim()
            : (existingCheckpoint == null ? null : existingCheckpoint.getCursor());
        String path = "/inventory/feed";
        if (since != null && !since.isBlank() && !"null".equals(since)) {
            path += "?since=" + encode(since);
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
        Map<String, Object> response;
        try {
            response = transport.call("oms", "GET", path, null, headers, null);
        } catch (RuntimeException e) {
            saveCheckpoint(scope, "oms-inventory", since, "FAILED", truncate(e.getMessage(), 500), 0L, null);
            throw e;
        }
        Object rawItems = response.get("items");
        if (!(rawItems instanceof List<?> list)) {
            saveCheckpoint(scope, "oms-inventory", since, "FAILED",
                "OMS inventory feed response is missing items array", 0L, null);
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OMS inventory feed response is missing items array");
        }
        List<Map<String, Object>> pageItems = new ArrayList<>();
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> map)) {
                saveCheckpoint(scope, "oms-inventory", since, "FAILED",
                    "OMS inventory feed item is not an object", 0L, null);
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OMS inventory feed item is not an object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> item = (Map<String, Object>) map;
            String sku = item.get("sku") == null ? null : String.valueOf(item.get("sku")).trim();
            if (sku == null || sku.isBlank()) {
                saveCheckpoint(scope, "oms-inventory", since, "FAILED",
                    "OMS inventory feed item missing sku", 0L, null);
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OMS inventory feed item missing sku");
            }
            pageItems.add(item);
        }
        LocalDateTime observedAt = LocalDateTime.now();
        LocalDateTime expiresAt = observedAt.plusSeconds(Math.max(omsProjectionTtlSeconds, 1));
        int upserted = 0;
        for (Map<String, Object> item : pageItems) {
            String sku = String.valueOf(item.get("sku")).trim();
            String nodeCode = firstNonBlank(text(item.get("nodeCode")), "DEFAULT");
            String channel = firstNonBlank(text(item.get("channel")), "web").toLowerCase(Locale.ROOT);
            String marketId = firstNonBlank(scope.getMarketId(), "cn");
            String sellingEntityId = firstNonBlank(scope.getSellingEntityId(), "DEFAULT");
            int availableQty = intValue(item.get("availableQty"), intValue(item.get("quantity"),
                Boolean.TRUE.equals(item.get("available")) ? 1 : 0));
            if (availableQty < 0) availableQty = 0;
            String version = firstNonBlank(text(item.get("version")), "unknown");
            InventorySellableProjection projection = inventoryProjectionRepository
                .findByTenantIdAndMaisonIdAndMarketIdAndSellingEntityIdAndNodeCodeAndChannelAndSku(
                    scope.getTenantId(), maisonId, marketId, sellingEntityId, nodeCode, channel, sku)
                .orElseGet(InventorySellableProjection::new);
            projection.setTenantId(scope.getTenantId());
            projection.setMaisonId(maisonId);
            projection.setMarketId(marketId);
            projection.setSellingEntityId(sellingEntityId);
            projection.setConnectorId(firstNonBlank(text(item.get("connectorId")), "oms-feed"));
            projection.setNodeCode(nodeCode);
            projection.setChannel(channel);
            projection.setSku(sku);
            projection.setStatus(availableQty > 0 ? "AVAILABLE" : "OUT_OF_STOCK");
            projection.setAvailable(availableQty > 0);
            projection.setQuantity(availableQty);
            projection.setSource("OMS_FEED");
            projection.setVersion(version);
            projection.setObservedAt(observedAt);
            projection.setExpiresAt(expiresAt);
            projection.setSimulated(false);
            projection.setMessage("OMS inventory feed snapshot");
            inventoryProjectionRepository.save(projection);
            upserted++;
        }
        String snapshotAt = text(response.get("snapshotAt"));
        String nextCursor = firstNonBlank(text(response.get("nextCursor")), snapshotAt, since);
        IntegrationSyncCheckpoint checkpoint = saveCheckpoint(scope, "oms-inventory", nextCursor,
            "SUCCESS", null, (long) upserted, snapshotAt);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("syncKey", "oms-inventory");
        out.put("status", "SUCCESS");
        out.put("source", "OMS_FEED");
        out.put("itemsSynced", upserted);
        out.put("cursor", checkpoint.getCursor());
        out.put("staleBefore", checkpoint.getStaleBefore());
        out.put("lastSyncedAt", checkpoint.getLastSyncedAt());
        return out;
    }

    public Map<String, Object> resetCheckpoint(TransactionScope scope, String key) {
        requireCommercialScope(scope);
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        String normalized = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        if (!List.of("ocp", "marketplace2", "marketplace", "oms-inventory").contains(normalized)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported checkpoint key: " + key);
        }
        String syncKey = normalized.startsWith("marketplace") ? "marketplace2"
            : "oms-inventory".equals(normalized) ? "oms-inventory" : "ocp";
        IntegrationSyncCheckpoint checkpoint = checkpointRepository
            .findByTenantIdAndMaisonIdAndSyncKey(scope.getTenantId(), maisonId, syncKey)
            .orElseGet(IntegrationSyncCheckpoint::new);
        checkpoint.setTenantId(scope.getTenantId());
        checkpoint.setMaisonId(maisonId);
        checkpoint.setSyncKey(syncKey);
        checkpoint.setCursor(null);
        checkpoint.setLastError(null);
        checkpoint.setLastStatus("IDLE");
        IntegrationSyncCheckpoint saved = checkpointRepository.save(checkpoint);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("syncKey", syncKey);
        out.put("status", saved.getLastStatus());
        out.put("cursor", null);
        out.put("repairedAt", LocalDateTime.now());
        return out;
    }

    public List<Map<String, Object>> conflicts(TransactionScope scope) {
        requireCommercialScope(scope);
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        List<Map<String, Object>> out = new ArrayList<>();
        for (SyncConflict conflict : conflictRepository.findByTenantIdAndMaisonIdOrderByCreatedAtDesc(
                scope.getTenantId(), maisonId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", conflict.getId());
            row.put("domain", conflict.getDomain());
            row.put("sourceId", conflict.getSourceId());
            row.put("existingVersion", conflict.getExistingVersion());
            row.put("incomingVersion", conflict.getIncomingVersion());
            row.put("resolution", conflict.getResolution());
            row.put("createdAt", conflict.getCreatedAt());
            out.add(row);
        }
        return out;
    }

    private int markStale(TransactionScope scope, String domain, String sourceId) {
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        MasterDataProjection projection = projectionRepository
            .findByTenantIdAndMaisonIdAndDomainAndSourceId(scope.getTenantId(), maisonId, domain, sourceId)
            .orElse(null);
        if (projection == null) return 0;
        if ("STALE".equals(projection.getSyncStatus())) return 0;
        projection.setSyncStatus("STALE");
        projectionRepository.save(projection);
        return 1;
    }

    public Map<String, Object> runMarketplaceSync(TransactionScope scope, Map<String, Object> body) {
        requireEnabled("marketplace2", marketplaceEnabled);
        requireCommercialScope(scope);
        if (commerceUrl == null || commerceUrl.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "ce.commerce.url is not configured; marketplace sync cannot hand off read-only orders");
        }
        String token = tokenIssuer.issueBearer(scope.getTenantId());
        String cursor = body != null && body.get("cursor") != null ? String.valueOf(body.get("cursor")) : null;
        int created = 0, updated = 0, idempotent = 0;
        int pages = 0;
        try {
            while (pages < MAX_PAGES) {
                pages++;
                StringBuilder path = new StringBuilder("/orders");
                if (cursor != null && !cursor.isBlank() && !"null".equals(cursor)) {
                    path.append("?cursor=").append(encode(cursor));
                }
                Map<String, String> headers = new LinkedHashMap<>();
                headers.put("X-CE-Tenant-Id", scope.getTenantId());
                if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
                Map<String, Object> response = transport.call("marketplace2", "GET", path.toString(), null, headers, null);
                Object rawOrders = response.get("items");
                if (!(rawOrders instanceof List<?> list)) {
                    throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                        "Marketplace feed response is missing items array");
                }
                for (Object raw : list) {
                    if (!(raw instanceof Map<?, ?> map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> order = (Map<String, Object>) map;
                    Map<String, Object> synced = handoffMarketplaceOrder(scope, token, order);
                    if (Boolean.TRUE.equals(synced.get("created"))) created++;
                    else if (Boolean.TRUE.equals(synced.get("updated"))) updated++;
                    else idempotent++;
                }
                boolean hasMore = Boolean.TRUE.equals(response.get("hasMore"));
                String nextCursor = response.get("nextCursor") == null ? null : String.valueOf(response.get("nextCursor"));
                if (!hasMore || nextCursor == null || nextCursor.isBlank() || nextCursor.equals(cursor)) {
                    cursor = nextCursor == null || nextCursor.isBlank() ? cursor : nextCursor;
                    break;
                }
                cursor = nextCursor;
            }
            IntegrationSyncCheckpoint checkpoint = saveCheckpoint(scope, "marketplace2", cursor,
                "SUCCESS", null, (long) (created + updated + idempotent), null);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("syncKey", "marketplace2");
            out.put("status", "SUCCESS");
            out.put("readOnly", true);
            out.put("created", created);
            out.put("updated", updated);
            out.put("idempotent", idempotent);
            out.put("itemsSynced", created + updated + idempotent);
            out.put("cursor", checkpoint.getCursor());
            out.put("lastSyncedAt", checkpoint.getLastSyncedAt());
            return out;
        } catch (RuntimeException e) {
            saveCheckpoint(scope, "marketplace2", null, "FAILED", truncate(e.getMessage(), 500),
                (long) (created + updated + idempotent), null);
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> handoffMarketplaceOrder(TransactionScope scope, String bearer, Map<String, Object> order) {
        try {
            String body = objectMapper.writeValueAsString(order);
            String base = commerceUrl.replaceAll("/+$", "");
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                    URI.create(base + "/api/v1/orders/marketplace-sync"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("Authorization", bearer)
                .header("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) builder.header("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) builder.header("X-CE-Market-Id", scope.getMarketId());
            if (scope.getSellingEntityId() != null) builder.header("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
            Object externalId = order.get("externalOrderId");
            if (externalId != null) {
                builder.header("Idempotency-Key", "marketplace-sync:" + externalId);
            }
            builder.POST(HttpRequest.BodyPublishers.ofString(body));
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Commerce marketplace order sync returned HTTP " + response.statusCode()
                        + ": " + truncate(response.body(), 200));
            }
            Map<String, Object> parsed = response.body() == null || response.body().isBlank()
                ? new LinkedHashMap<>() : objectMapper.readValue(response.body(), Map.class);
            Object data = parsed.get("data");
            if (data instanceof Map<?, ?> map) return (Map<String, Object>) map;
            return parsed;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Commerce marketplace order sync failed: " + e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> status(TransactionScope scope) {
        requireCommercialScope(scope);
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        List<IntegrationSyncCheckpoint> rows = checkpointRepository
            .findByTenantIdAndMaisonIdOrderBySyncKeyAsc(scope.getTenantId(), maisonId);
        List<Map<String, Object>> checkpoints = new ArrayList<>();
        for (IntegrationSyncCheckpoint row : rows) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("syncKey", row.getSyncKey());
            view.put("status", row.getLastStatus());
            view.put("cursor", row.getCursor());
            view.put("lastError", row.getLastError());
            view.put("itemsSynced", row.getItemsSynced());
            view.put("staleBefore", row.getStaleBefore());
            view.put("lastSyncedAt", row.getLastSyncedAt());
            view.put("updatedAt", row.getUpdatedAt());
            boolean stale = row.getLastSyncedAt() == null
                || row.getLastSyncedAt().isBefore(LocalDateTime.now().minusHours(STALE_HOURS))
                || "FAILED".equals(row.getLastStatus());
            view.put("stale", stale);
            view.put("lagSeconds", row.getLastSyncedAt() == null ? null
                : java.time.Duration.between(row.getLastSyncedAt(), LocalDateTime.now()).getSeconds());
            checkpoints.add(view);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ocpEnabled", ocpEnabled);
        out.put("marketplace2Enabled", marketplaceEnabled);
        out.put("omsInventoryEnabled", omsInventoryEnabled);
        out.put("schedulerEnabled", schedulerEnabled);
        out.put("checkpoints", checkpoints);
        return out;
    }

    @Scheduled(fixedDelayString = "${ce.integrations.sync.scheduler.interval-ms:300000}",
        initialDelayString = "${ce.integrations.sync.scheduler.initial-delay-ms:60000}")
    public void scheduledSync() {
        if (!schedulerEnabled || schedulerTenantId == null || schedulerTenantId.isBlank()
                || "group".equalsIgnoreCase(schedulerTenantId)) {
            return;
        }
        TransactionScope scope = TransactionScope.builder()
            .tenantId(schedulerTenantId.trim())
            .maisonId(schedulerMaisonId == null || schedulerMaisonId.isBlank()
                ? schedulerTenantId.trim() : schedulerMaisonId.trim())
            .build();
        TransactionScopeContext.set(scope);
        try {
            if (ocpEnabled) {
                try { runOcpSync(scope, Map.of()); } catch (Exception e) { log.warn("Scheduled OCP sync failed: {}", e.getMessage()); }
            }
            if (marketplaceEnabled) {
                try { runMarketplaceSync(scope, Map.of()); } catch (Exception e) { log.warn("Scheduled marketplace sync failed: {}", e.getMessage()); }
            }
            if (omsInventoryEnabled) {
                try { runOmsInventorySync(scope, Map.of()); } catch (Exception e) { log.warn("Scheduled OMS inventory sync failed: {}", e.getMessage()); }
            }
        } finally {
            TransactionScopeContext.clear();
        }
    }

    private IntegrationSyncCheckpoint saveCheckpoint(TransactionScope scope, String key, String cursor,
                                                     String status, String error, long items, String staleBefore) {
        String maisonId = scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId();
        IntegrationSyncCheckpoint checkpoint = checkpointRepository
            .findByTenantIdAndMaisonIdAndSyncKey(scope.getTenantId(), maisonId, key)
            .orElseGet(IntegrationSyncCheckpoint::new);
        checkpoint.setTenantId(scope.getTenantId());
        checkpoint.setMaisonId(maisonId);
        checkpoint.setSyncKey(key);
        if (cursor != null) checkpoint.setCursor(truncate(cursor, 500));
        checkpoint.setLastStatus(status);
        checkpoint.setLastError(error);
        checkpoint.setItemsSynced(items);
        if (staleBefore != null) checkpoint.setStaleBefore(staleBefore);
        if ("SUCCESS".equals(status)) checkpoint.setLastSyncedAt(LocalDateTime.now());
        return checkpointRepository.save(checkpoint);
    }

    @SuppressWarnings("unchecked")
    private List<String> resolveDomains(Map<String, Object> body) {
        if (body != null && body.get("domains") instanceof List<?> list && !list.isEmpty()) {
            List<String> domains = new ArrayList<>();
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    domains.add(String.valueOf(item).trim().toLowerCase(Locale.ROOT));
                }
            }
            if (!domains.isEmpty()) return domains;
        }
        return DEFAULT_OCP_DOMAINS;
    }

    private void requireEnabled(String key, boolean enabled) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Sync worker '" + key + "' is disabled (ce.integrations.sync." + key + ".enabled=false)");
        }
    }

    private void requireCommercialScope(TransactionScope scope) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot run commercial sync workers");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record DomainResult(int items, int staleMarked, int conflicts, String nextCursor, String staleBefore) {}

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static int intValue(Object raw, int fallback) {
        if (raw instanceof Number n) return n.intValue();
        if (raw == null) return fallback;
        try { return Integer.parseInt(String.valueOf(raw).trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

}
