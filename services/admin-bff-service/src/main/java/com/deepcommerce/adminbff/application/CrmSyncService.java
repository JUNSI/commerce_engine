package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.application.CrmSyncGateway.*;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public final class CrmSyncService {
    private final ObjectProvider<CrmSyncGateway> gateways;

    public CrmSyncService(ObjectProvider<CrmSyncGateway> gateways) {
        this.gateways = gateways;
    }

    private CrmSyncGateway gateway() {
        var candidates = gateways.stream().limit(2).toList();
        if (candidates.size() != 1) throw unavailable();
        return candidates.get(0);
    }

    private static Access access(String vendor, Operation operation) {
        var user = UserContext.get();
        if (user == null || !ScopeIdentifier.isExact(user.getUserId())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        var scope = user.getActiveTransactionScope();
        var channels = user.getChannelScope();
        if (scope == null || !scope.isValid() || channels == null || channels.isEmpty()
                || !channels.stream().allMatch(ScopeIdentifier::isExact)
                || !user.hasPermission(switch (operation) {
                    case LIST, PRODUCT_HISTORY, SUMMARY, READ_TAGS -> "ic:adp:view";
                    case RETRY, CONTACT, ADD_TAGS, REMOVE_TAGS, CAMPAIGN, EVENT, PRODUCT -> "ic:adp:edit";
                })) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!ScopeIdentifier.isExact(vendor)) throw invalid();
        return new Access(user.getUserId(), scope, channels, vendor, operation);
    }

    private static Binding validate(Access access, Sync row) {
        if (row == null || row.binding() == null || row.state() == null || row.revision() < 0
                || row.retryCount() < 0) throw unavailable();
        var key = row.binding();
        if (!access.scope().equals(key.scope()) || !access.vendor().equals(key.vendor())
                || !ScopeIdentifier.isExact(key.channel()) || !access.channels().contains(key.channel())) throw hidden();
        if (key.id() <= 0 || key.type() == null || !ScopeIdentifier.isExact(key.commandId())
                || (key.type() == Type.PRODUCT_SYNC && !ScopeIdentifier.isExact(key.sku()))
                || (key.type() == Type.CONTACT_SYNC && !ScopeIdentifier.isExact(key.customerId()))) throw unavailable();
        return key;
    }

    private static String identifier(Object value) {
        if (!(value instanceof String id) || !ScopeIdentifier.isExact(id)) throw invalid();
        return id;
    }

    private static List<String> identifiers(Object value) {
        if (!(value instanceof List<?> items) || items.isEmpty() || items.size() > 100) throw invalid();
        var ids = items.stream().map(CrmSyncService::identifier).toList();
        if (new HashSet<>(ids).size() != ids.size()) throw invalid();
        return ids;
    }

    private static void fields(Map<String, Object> body, String... allowed) {
        if (body == null || !Set.of(allowed).containsAll(body.keySet())) throw invalid();
    }

    public Map<String, Object> contact(String vendor, Map<String, Object> body) {
        var access = access(vendor, Operation.CONTACT);
        fields(body, "customerId");
        return submit(new Intent(access, identifier(body.get("customerId")), null, null, null,
                List.of(), List.of()), Type.CONTACT_SYNC);
    }

    public Map<String, Object> product(String vendor, Map<String, Object> body) {
        var access = access(vendor, Operation.PRODUCT);
        // Legacy console display fields never override the authoritative product.
        fields(body, "sku", "name", "price", "category", "status");
        return submit(new Intent(access, null, identifier(body.get("sku")), null, null,
                List.of(), List.of()), Type.PRODUCT_SYNC);
    }

    public Map<String, Object> event(String vendor, Map<String, Object> body) {
        var access = access(vendor, Operation.EVENT);
        fields(body, "customerId", "eventType");
        return submit(new Intent(access, identifier(body.get("customerId")), null, null,
                identifier(body.get("eventType")), List.of(), List.of()), Type.EVENT_SYNC);
    }

    public Map<String, Object> campaign(String vendor, String campaignId, Map<String, Object> body) {
        var access = access(vendor, Operation.CAMPAIGN);
        fields(body, "customerIds");
        return submit(new Intent(access, null, null, identifier(campaignId), null,
                List.of(), identifiers(body.get("customerIds"))), Type.CAMPAIGN_SEND);
    }

    public Map<String, Object> changeTags(String vendor, String customerId, Map<String, Object> body, boolean remove) {
        var access = access(vendor, remove ? Operation.REMOVE_TAGS : Operation.ADD_TAGS);
        fields(body, "tags");
        return submit(new Intent(access, identifier(customerId), null, null, null,
                identifiers(body.get("tags")), List.of()), Type.TAG_SYNC);
    }

    private static Plan resolve(CrmSyncGateway gateway, Intent intent) {
        var plan = gateway.resolve(intent).orElseThrow(CrmSyncService::hidden);
        if (!intent.equals(plan.intent()) || !ScopeIdentifier.isExact(plan.channel())
                || !intent.access().channels().contains(plan.channel())) throw hidden();
        if (!ScopeIdentifier.isExact(plan.commandId()) || plan.revision() < 0) throw unavailable();
        return plan;
    }

    public Map<String, Object> tags(String vendor, String customerId) {
        var intent = new Intent(access(vendor, Operation.READ_TAGS), identifier(customerId),
                null, null, null, List.of(), List.of());
        var gateway = gateway();
        var plan = resolve(gateway, intent);
        var result = gateway.readTags(plan);
        if (result == null || !plan.equals(result.plan())
                || !result.values().stream().allMatch(ScopeIdentifier::isExact)
                || new HashSet<>(result.values()).size() != result.values().size()) throw unavailable();
        return Map.of("customerId", customerId, "tags", result.values());
    }

    private Map<String, Object> submit(Intent intent, Type type) {
        var gateway = gateway();
        var plan = resolve(gateway, intent);
        var receipt = gateway.submit(plan);
        if (receipt == null || !plan.equals(receipt.plan())) throw unavailable();
        var saved = receipt.accepted();
        var key = validate(intent.access(), saved);
        if (key.type() != type || !plan.channel().equals(key.channel()) || !plan.commandId().equals(key.commandId())
                || !Objects.equals(intent.customerId(), key.customerId()) || !Objects.equals(intent.sku(), key.sku())
                || saved.state() != State.PENDING || saved.retryCount() != 0) throw unavailable();
        return Map.of("syncRecordId", key.id(), "status", saved.state().name());
    }

    public PageResult<Map<String, Object>> records(String vendor, int page, int size) {
        var access = access(vendor, Operation.LIST);
        if (page < 0 || size < 1 || size > 100) throw invalid();
        return read(new Query(access, page, size));
    }

    public List<Map<String, Object>> productHistory(String vendor, String sku) {
        var access = access(vendor, Operation.PRODUCT_HISTORY);
        if (!ScopeIdentifier.isExact(sku)) throw invalid();
        var result = gateway().productHistory(access, sku);
        if (result == null || !access.equals(result.access()) || !sku.equals(result.sku())) throw unavailable();
        return checkedRows(access, sku, result.rows());
    }

    private PageResult<Map<String, Object>> read(Query query) {
        var page = gateway().records(query);
        long offset = (long) query.page() * query.size();
        if (page == null || !query.equals(page.query()) || page.total() < 0
                || page.rows().size() != Math.min(query.size(), Math.max(0L, page.total() - offset))) throw unavailable();
        return new PageResult<>(checkedRows(query.access(), null, page.rows()), page.total(),
                query.page(), query.size(), offset + page.rows().size() < page.total());
    }

    private static List<Map<String, Object>> checkedRows(Access access, String sku, List<Sync> rows) {
        var ids = new HashSet<Long>();
        for (var row : rows) {
            var key = validate(access, row);
            if (!ids.add(key.id())) throw unavailable();
            if (sku != null && (key.type() != Type.PRODUCT_SYNC || !sku.equals(key.sku()))) throw hidden();
        }
        return rows.stream().map(CrmSyncService::view).toList();
    }

    public Map<String, Object> summary(String vendor) {
        var access = access(vendor, Operation.SUMMARY);
        var counts = gateway().summary(access);
        if (counts == null || !access.equals(counts.access())) throw unavailable();
        long total = 0;
        for (long n : new long[]{counts.pending(), counts.syncing(), counts.failed(), counts.success(),
                counts.retrying(), counts.cancelled()}) {
            if (n < 0 || n > Long.MAX_VALUE - total) throw unavailable();
            total += n;
        }
        return Map.of("pending", counts.pending(), "syncing", counts.syncing(), "failed", counts.failed(),
                "success", counts.success(), "retrying", counts.retrying(), "cancelled", counts.cancelled(), "total", total);
    }

    public Map<String, Object> retry(String vendor, Long id) {
        var access = access(vendor, Operation.RETRY);
        if (id == null || id <= 0) throw invalid();
        var gateway = gateway();
        var previous = gateway.findForRetry(access, id).orElseThrow(CrmSyncService::hidden);
        var key = validate(access, previous);
        if (key.id() != id) throw hidden();
        if (previous.state() != State.FAILED || previous.retryCount() == Integer.MAX_VALUE
                || previous.revision() == Long.MAX_VALUE) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var request = new Retry(access, previous);
        var receipt = gateway.enqueue(request);
        if (receipt == null || !request.equals(receipt.request())) throw unavailable();
        var saved = receipt.accepted();
        if (!key.equals(validate(access, saved)) || saved.state() != State.RETRYING
                || saved.revision() <= previous.revision() || saved.retryCount() != previous.retryCount() + 1) {
            throw unavailable();
        }
        return view(saved);
    }

    private static Map<String, Object> view(Sync row) {
        var key = row.binding();
        Map<String, Object> result = new HashMap<>();
        result.put("id", key.id());
        result.put("customerId", key.customerId());
        result.put("sku", key.sku());
        result.put("vendor", key.vendor());
        result.put("syncType", key.type().name());
        result.put("direction", "CE_TO_CRM");
        result.put("status", row.state().name());
        result.put("retryCount", row.retryCount());
        result.put("createdAt", row.createdAt());
        result.put("updatedAt", row.updatedAt());
        result.put("errorMessage", row.state() == State.FAILED ? "ADAPTER_CALL_FAILED" : null);
        return result;
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    private static ResponseStatusException hidden() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
}
