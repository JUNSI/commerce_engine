package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.application.OmsSyncGateway.*;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class OmsSyncService {
    private final ObjectProvider<OmsSyncGateway> gateways;

    public OmsSyncService(ObjectProvider<OmsSyncGateway> gateways) {
        this.gateways = gateways;
    }

    private OmsSyncGateway gateway() {
        var gateway = gateways.getIfUnique();
        if (gateway == null) throw unavailable();
        return gateway;
    }

    private static Access access(String vendor, boolean write) {
        var user = UserContext.get();
        if (user == null || !exact(user.getUserId())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var scope = user.getActiveTransactionScope();
        var channels = user.getChannelScope();
        if (scope == null || !scope.isValid() || !exact(scope.getTenantId()) || !exact(scope.getMaisonId())
                || !exact(scope.getMarketId()) || !exact(scope.getSellingEntityId())
                || channels == null || channels.isEmpty() || !channels.stream().allMatch(OmsSyncService::exact)
                || !user.hasPermission(write ? "ic:adp:edit" : "ic:adp:view")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!exact(vendor)) throw invalid();
        return new Access(user.getUserId(), scope, channels, vendor);
    }

    private static boolean exact(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip()) && !value.contains("*")
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static void requireOrder(Access access, Order order) {
        if (order == null || !access.scope().equals(order.scope()) || !access.vendor().equals(order.vendor())
                || !exact(order.channel()) || !access.channels().contains(order.channel()) || order.orderId() <= 0
                || !exact(order.orderNo()) || order.revision() < 0 || !exact(order.status())) throw hidden();
    }

    private static void requireRecord(Access access, Sync record) {
        if (record == null || record.id() <= 0 || record.revision() < 0 || record.retryCount() < 0
                || record.type() == null || record.status() == null) throw hidden();
        requireOrder(access, record.order());
    }

    public Map<String, Object> request(String vendor, Map<String, Object> body, Action action) {
        var access = access(vendor, true);
        if (action == null || action == Action.RETRY || body == null
                || !(body.get("orderNo") instanceof String number) || !exact(number)
                || !Set.of("orderNo", "syncType").containsAll(body.keySet())
                || (body.containsKey("syncType") && (action != Action.ENQUEUE || !"ORDER_PUSH".equals(body.get("syncType"))))) {
            throw invalid();
        }
        var gateway = gateway();
        var order = gateway.order(access, number).orElseThrow(OmsSyncService::hidden);
        requireOrder(access, order);
        if (!number.equals(order.orderNo())) throw hidden();
        return submit(gateway, new Command(access, action, order, null));
    }

    public Map<String, Object> retry(String vendor, Long id) {
        var access = access(vendor, true);
        if (id == null || id <= 0) throw invalid();
        var gateway = gateway();
        var record = gateway.record(access, id).orElseThrow(OmsSyncService::hidden);
        requireRecord(access, record);
        if (id != record.id()) throw hidden();
        if (record.type() != Type.ORDER_PUSH || record.status() != State.FAILED) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var order = gateway.order(access, record.order().orderNo()).orElseThrow(OmsSyncService::hidden);
        requireOrder(access, order);
        if (!record.order().equals(order)) throw hidden();
        return submit(gateway, new Command(access, Action.RETRY, order, record));
    }

    private static Map<String, Object> submit(OmsSyncGateway gateway, Command command) {
        var receipt = gateway.submit(command);
        if (receipt == null || !command.equals(receipt.command())) throw unavailable();
        var saved = receipt.record();
        requireRecord(command.access(), saved);
        var type = command.action() == Action.CANCEL ? Type.ORDER_CANCEL : Type.ORDER_PUSH;
        if (!command.order().equals(saved.order()) || saved.type() != type
                || (command.action() == Action.ENQUEUE && saved.status() != State.PENDING)
                || (command.previous() == null && saved.retryCount() != 0)) throw unavailable();
        if (command.previous() != null && (saved.id() != command.previous().id()
                || saved.revision() <= command.previous().revision()
                || saved.retryCount() != command.previous().retryCount() + 1)) throw unavailable();
        return view(saved);
    }

    private static Map<String, Object> view(Sync record) {
        return Map.of("id", record.id(), "orderNo", record.order().orderNo(), "vendor", record.order().vendor(),
                "syncType", record.type().name(), "status", record.status().name(), "retryCount", record.retryCount());
    }

    public PageResult<Map<String, Object>> records(String vendor, int page, int size) {
        var access = access(vendor, false);
        requirePage(page, size);
        var result = gateway().records(access, page, size);
        if (result == null || !access.equals(result.access()) || result.rows().size() > size
                || result.total() < result.rows().size()) throw unavailable();
        result.rows().forEach(row -> requireRecord(access, row));
        return new PageResult<>(result.rows().stream().map(OmsSyncService::view).toList(), result.total(),
                page, size, ((long) page + 1) * size < result.total());
    }

    public Map<String, Object> summary(String vendor) {
        var access = access(vendor, false);
        var counts = gateway().summary(access);
        if (counts == null || !access.equals(counts.access())) throw unavailable();
        long total = 0;
        for (long count : new long[]{counts.pending(), counts.syncing(), counts.failed(), counts.success(), counts.retrying()}) {
            if (count < 0 || Long.MAX_VALUE - total < count) throw unavailable();
            total += count;
        }
        return Map.of("pending", counts.pending(), "syncing", counts.syncing(), "failed", counts.failed(),
                "success", counts.success(), "retrying", counts.retrying(), "total", total);
    }

    public List<Map<String, Object>> reconcile(String vendor, int page, int size) {
        var access = access(vendor, false);
        requirePage(page, size);
        var rows = gateway().reconcile(access, page, size);
        if (rows == null || rows.size() > size) throw unavailable();
        return rows.stream().map(row -> {
            requireOrder(access, row.order());
            if (row.sync() != null) {
                requireRecord(access, row.sync());
                if (!row.order().equals(row.sync().order())) throw hidden();
            }
            return Map.<String, Object>of("orderNo", row.order().orderNo(), "ceStatus", row.order().status(),
                    "omsStatus", row.sync() == null ? "NOT_SYNCED" : row.sync().status().name(),
                    "syncType", row.sync() == null ? "-" : row.sync().type().name(), "consistent", false);
        }).toList();
    }

    private static void requirePage(int page, int size) {
        if (page < 0 || size <= 0 || size > 100) throw invalid();
    }

    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    private static ResponseStatusException hidden() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
}
