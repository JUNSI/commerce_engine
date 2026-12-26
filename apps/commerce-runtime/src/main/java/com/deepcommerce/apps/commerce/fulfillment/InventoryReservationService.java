package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * CE inventory reservation orchestration (projection over OMS stock authority).
 * Reserve/release/convert are idempotent and audited through the external action ledger.
 * Enabled only when ce.inventory.reservation.enabled=true; otherwise fails closed.
 */
@Service
@RequiredArgsConstructor
public class InventoryReservationService {

    @Data
    public static class ReservationItem {
        private String sku;
        private int quantity;
        public ReservationItem() {}
        public ReservationItem(String sku, int quantity) { this.sku = sku; this.quantity = quantity; }
    }

    private final InventoryReservationRepository repository;
    private final ExternalActionLedgerService ledgerService;
    private final CommerceIntegrationClient integrationClient;
    private final Environment environment;

    @Value("${ce.inventory.reservation.enabled:false}")
    private boolean reservationEnabled;

    @Value("${ce.inventory.reservation.ttl-minutes:20}")
    private long ttlMinutes;

    @Value("${ce.inventory.reservation.expiry-sweep-enabled:false}")
    private boolean expirySweepEnabled;

    public boolean isEnabled() {
        return reservationEnabled;
    }

    public void requireEnabled() {
        if (!reservationEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Inventory reservation is disabled (ce.inventory.reservation.enabled=false)");
        }
    }

    public List<InventoryReservation> reserveOrder(TransactionScope scope, String orderNo,
                                                    List<ReservationItem> items, String storeCode,
                                                    String channel) {
        return reserveOrder(scope, orderNo, items, storeCode, channel, null);
    }

    public List<InventoryReservation> reserveOrder(TransactionScope scope, String orderNo,
                                                    List<ReservationItem> items, String storeCode,
                                                    String channel, Integer expiresInSeconds) {
        requireEnabled();
        requireScope(scope);
        if (orderNo == null || orderNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        if (items == null || items.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reservation items are required");
        }
        List<InventoryReservation> existing = repository
            .findByTenantIdAndOrderNoOrderByCreatedAtAsc(scope.getTenantId(), orderNo.trim());
        boolean complete = existing.size() == items.size() && items.stream().allMatch(item ->
            existing.stream().anyMatch(r -> item.getSku() != null && item.getSku().equals(r.getSku())
                && List.of("RESERVED", "CONVERTED").contains(r.getStatus())));
        if (complete) {
            return existing;
        }
        List<InventoryReservation> result = new ArrayList<>();
        for (ReservationItem item : items) {
            if (item == null || item.getSku() == null || item.getSku().isBlank() || item.getQuantity() <= 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "reservation item requires sku and positive quantity");
            }
            String sku = item.getSku().trim();
            InventoryReservation existingRow = existing.stream()
                .filter(r -> sku.equals(r.getSku())).findFirst().orElse(null);
            if (existingRow != null && List.of("RESERVED", "CONVERTED").contains(existingRow.getStatus())) {
                result.add(existingRow);
                continue;
            }
            InventoryReservation row;
            String reservationNo;
            String idempotencyKey;
            if (existingRow != null && List.of("PENDING", "FAILED").contains(existingRow.getStatus())) {
                // Retry reuses the same reservationNo and idempotency key so a lost response cannot double-reserve.
                row = existingRow;
                reservationNo = existingRow.getReservationNo();
                idempotencyKey = existingRow.getIdempotencyKey();
            } else {
                reservationNo = "IR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
                idempotencyKey = "inventory-reserve:" + orderNo.trim() + ":" + sku + ":" + reservationNo;
                row = new InventoryReservation();
                row.setReservationNo(reservationNo);
                row.setTenantId(scope.getTenantId());
                row.setMaisonId(scope.getMaisonId());
                row.setMarketId(scope.getMarketId());
                row.setSellingEntityId(scope.getSellingEntityId());
                row.setOrderNo(orderNo.trim());
                row.setSku(sku);
                row.setQuantity(item.getQuantity());
                row.setStoreCode(storeCode);
                row.setChannel(channel);
                row.setStatus("PENDING");
                row.setIdempotencyKey(idempotencyKey);
                if (expiresInSeconds != null) {
                    row.setExpiresAt(LocalDateTime.now().plusSeconds(Math.max(expiresInSeconds, 0)));
                } else {
                    row.setExpiresAt(LocalDateTime.now().plusMinutes(Math.max(ttlMinutes, 1)));
                }
                row = repository.save(row);
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("orderNo", orderNo.trim());
            payload.put("sku", sku);
            payload.put("quantity", item.getQuantity());
            if (storeCode != null && !storeCode.isBlank()) payload.put("storeCode", storeCode);
            if (channel != null && !channel.isBlank()) payload.put("channel", channel);
            payload.put("reservationNo", reservationNo);
            try {
                Map<String, Object> response = ledgerService.execute(scope, null, orderNo.trim(),
                    "INVENTORY_RESERVE", idempotencyKey, null,
                    () -> integrationClient.omsInventoryReserve(scope, payload, idempotencyKey));
                row.setStatus("RESERVED");
                String ext = firstNonBlank(text(response.get("reservationNo")), text(response.get("externalReference")));
                row.setExternalReference(ext == null ? reservationNo : ext);
                row.setFailureReason(null);
                row = repository.save(row);
                result.add(row);
            } catch (RuntimeException e) {
                row.setStatus("FAILED");
                row.setFailureReason(truncate(e.getMessage(), 500));
                repository.save(row);
                if (e instanceof DcException dc) throw dc;
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Inventory reservation failed for sku " + sku);
            }
        }
        return result;
    }

    public Map<String, Object> adjust(TransactionScope scope, Map<String, Object> body) {
        requireEnabled();
        requireScope(scope);
        if (body == null || body.get("sku") == null || String.valueOf(body.get("sku")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required for inventory adjustment");
        }
        String sku = String.valueOf(body.get("sku")).trim();
        Object qtyRaw = body.get("quantity");
        if (!(qtyRaw instanceof Number n) || n.intValue() == 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "non-zero numeric quantity is required for adjustment");
        }
        int quantity = n(qtyRaw).intValue();
        String nodeCode = body.get("nodeCode") == null ? "DEFAULT" : String.valueOf(body.get("nodeCode")).trim();
        String reason = body.get("reason") == null ? "MANUAL_ADJUSTMENT" : String.valueOf(body.get("reason")).trim();
        String targetId = body.get("targetId") == null ? sku : String.valueOf(body.get("targetId")).trim();
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            environment, "INVENTORY_ADJUST", "INVENTORY", targetId, null);
        String key = "inventory-adjust:" + sku + ":" + quantity + ":" + nodeCode + ":"
            + (body.get("idempotencyKey") == null ? UUID.randomUUID().toString().substring(0, 8)
                : String.valueOf(body.get("idempotencyKey")));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sku", sku);
        payload.put("quantity", Math.abs(quantity));
        payload.put("delta", quantity);
        payload.put("nodeCode", nodeCode);
        payload.put("reason", reason);
        payload.put("adjustment", true);
        if (scope.getMaisonId() != null) payload.put("maisonId", scope.getMaisonId());
        payload.put("tenantId", scope.getTenantId());
        Map<String, Object> response = ledgerService.execute(scope, null,
            body.get("orderNo") == null ? "ADJUST-" + sku : String.valueOf(body.get("orderNo")),
            "INVENTORY_ADJUST", key, null,
            () -> integrationClient.omsInventorySync(scope, payload, key));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sku", sku);
        out.put("delta", quantity);
        out.put("nodeCode", nodeCode);
        out.put("reason", reason);
        out.put("status", response.getOrDefault("status", "SYNCED"));
        out.put("simulated", response.getOrDefault("simulated", false));
        out.put("source", response.getOrDefault("source", "SPOKE_HTTP:oms"));
        out.put("omsResponse", response);
        out.put("idempotencyKey", key);
        return out;
    }

    private static Number n(Object raw) {
        return raw instanceof Number number ? number : null;
    }

    public List<InventoryReservation> releaseOrder(TransactionScope scope, String orderNo, String reason) {
        requireEnabled();
        requireScope(scope);
        List<InventoryReservation> rows = repository.findByTenantIdAndOrderNoOrderByCreatedAtAsc(
            scope.getTenantId(), orderNo == null ? "" : orderNo.trim());
        List<InventoryReservation> result = new ArrayList<>();
        for (InventoryReservation row : rows) {
            if ("RESERVED".equals(row.getStatus())) {
                result.add(releaseRow(scope, row, reason == null ? "ORDER_CANCELLED" : reason, "RELEASED"));
            } else {
                result.add(row);
            }
        }
        return result;
    }

    public List<InventoryReservation> releasePartial(TransactionScope scope, String orderNo, String sku,
                                                     int quantity, String reason, String requestId) {
        requireEnabled();
        requireScope(scope);
        if (orderNo == null || orderNo.isBlank() || sku == null || sku.isBlank() || quantity <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo, sku and positive quantity are required");
        }
        String req = requestId == null || requestId.isBlank()
            ? UUID.randomUUID().toString().replace("-", "") : requestId.trim();
        List<InventoryReservation> rows = repository
            .findByTenantIdAndOrderNoOrderByCreatedAtAsc(scope.getTenantId(), orderNo.trim()).stream()
            .filter(r -> sku.trim().equals(r.getSku()) && "RESERVED".equals(r.getStatus()))
            .toList();
        List<InventoryReservation> updated = new ArrayList<>();
        int remaining = quantity;
        for (InventoryReservation row : rows) {
            if (remaining <= 0) break;
            int take = Math.min(remaining, row.getQuantity() == null ? 0 : row.getQuantity());
            if (take <= 0) continue;
            if (take == row.getQuantity()) {
                updated.add(releaseRow(scope, row, reason == null ? "PARTIAL_CANCEL" : reason, "RELEASED"));
            } else {
                String idempotencyKey = "inventory-release-partial:" + req + ":" + row.getReservationNo();
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("reservationNo", row.getReservationNo());
                payload.put("externalReference", row.getExternalReference());
                payload.put("orderNo", row.getOrderNo());
                payload.put("sku", row.getSku());
                payload.put("quantity", take);
                payload.put("reason", reason == null ? "PARTIAL_CANCEL" : reason);
                try {
                    Map<String, Object> response = ledgerService.execute(scope, null, row.getOrderNo(),
                        "INVENTORY_RELEASE", idempotencyKey, null,
                        () -> integrationClient.omsInventoryRelease(scope, payload, idempotencyKey));
                    if (!Boolean.TRUE.equals(response.get("idempotentReplay"))) {
                        row.setQuantity(row.getQuantity() - take);
                        row.setFailureReason(reason == null ? "PARTIAL_CANCEL" : reason);
                        row = repository.save(row);
                    }
                    updated.add(row);
                    remaining -= take;
                } catch (RuntimeException e) {
                    row.setFailureReason(truncate(e.getMessage(), 500));
                    repository.save(row);
                    if (e instanceof DcException dc) throw dc;
                    throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Inventory partial release failed");
                }
            }
        }
        if (remaining == quantity) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "No RESERVED inventory found to release for " + orderNo + "/" + sku);
        }
        return updated;
    }

    public List<InventoryReservation> convertOrder(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        List<InventoryReservation> rows = repository.findByTenantIdAndOrderNoOrderByCreatedAtAsc(
            scope.getTenantId(), orderNo == null ? "" : orderNo.trim());
        List<InventoryReservation> result = new ArrayList<>();
        for (InventoryReservation row : rows) {
            if (List.of("CONVERTED", "RELEASED", "EXPIRED", "CANCELLED", "FAILED").contains(row.getStatus())) {
                result.add(row);
                continue;
            }
            if (!"RESERVED".equals(row.getStatus())) {
                result.add(row);
                continue;
            }
            String idempotencyKey = "inventory-convert:" + row.getReservationNo();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("reservationNo", row.getReservationNo());
            payload.put("externalReference", row.getExternalReference());
            payload.put("orderNo", row.getOrderNo());
            payload.put("sku", row.getSku());
            payload.put("quantity", row.getQuantity());
            try {
                ledgerService.execute(scope, null, row.getOrderNo(), "INVENTORY_CONVERT",
                    idempotencyKey, null, () -> integrationClient.omsInventoryConvert(scope, payload, idempotencyKey));
                row.setStatus("CONVERTED");
                row.setFailureReason(null);
                result.add(repository.save(row));
            } catch (RuntimeException e) {
                row.setFailureReason(truncate(e.getMessage(), 500));
                repository.save(row);
                if (e instanceof DcException dc) throw dc;
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Inventory convert failed");
            }
        }
        return result;
    }

    private InventoryReservation releaseRow(TransactionScope scope, InventoryReservation row,
                                            String reason, String finalStatus) {
        String idempotencyKey = "inventory-release:" + row.getReservationNo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reservationNo", row.getReservationNo());
        payload.put("externalReference", row.getExternalReference());
        payload.put("orderNo", row.getOrderNo());
        payload.put("sku", row.getSku());
        payload.put("quantity", row.getQuantity());
        payload.put("reason", reason);
        try {
            ledgerService.execute(scope, null, row.getOrderNo(), "INVENTORY_RELEASE",
                idempotencyKey, null, () -> integrationClient.omsInventoryRelease(scope, payload, idempotencyKey));
            row.setStatus(finalStatus == null ? "RELEASED" : finalStatus);
            row.setFailureReason(reason);
            return repository.save(row);
        } catch (RuntimeException e) {
            row.setFailureReason(truncate(e.getMessage(), 500));
            repository.save(row);
            if (e instanceof DcException dc) throw dc;
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Inventory release failed");
        }
    }

    @Scheduled(fixedDelayString = "${ce.inventory.reservation.expiry-sweep-ms:60000}",
        initialDelayString = "${ce.inventory.reservation.expiry-sweep-initial-delay-ms:60000}")
    public void scheduledExpireDue() {
        if (!reservationEnabled || !expirySweepEnabled) return;
        try {
            int expired = expireDue();
            if (expired > 0) {
                org.slf4j.LoggerFactory.getLogger(InventoryReservationService.class)
                    .info("Inventory reservation expiry sweep released {} reservation(s)", expired);
            }
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(InventoryReservationService.class)
                .warn("Inventory reservation expiry sweep failed: {}", e.getMessage());
        }
    }

    public int expireDue() {
        if (!reservationEnabled) return 0;
        List<InventoryReservation> rows = repository
            .findByStatusAndExpiresAtBefore("RESERVED", LocalDateTime.now());
        int expired = 0;
        for (InventoryReservation row : rows) {
            TransactionScope scope = TransactionScope.builder()
                .tenantId(row.getTenantId()).maisonId(row.getMaisonId())
                .marketId(row.getMarketId()).sellingEntityId(row.getSellingEntityId()).build();
            try {
                releaseRow(scope, row, "RESERVATION_EXPIRED", "EXPIRED");
                expired++;
            } catch (RuntimeException ignored) {
                // Leave row RESERVED with failureReason; next sweep/retry handles reconciliation.
            }
        }
        return expired;
    }

    public Map<String, Object> list(TransactionScope scope, String orderNo) {
        requireScope(scope);
        List<InventoryReservation> rows = orderNo == null || orderNo.isBlank()
            ? repository.findAll().stream()
                .filter(r -> scope.getTenantId().equals(r.getTenantId())
                    && matchesScope(scope, r))
                .toList()
            : repository.findByTenantIdAndOrderNoOrderByCreatedAtAsc(scope.getTenantId(), orderNo.trim());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", rows.stream().map(this::view).toList());
        out.put("total", rows.size());
        return out;
    }

    public Map<String, Object> reconcile(TransactionScope scope, String orderNo) {
        requireScope(scope);
        List<InventoryReservation> rows = orderNo == null || orderNo.isBlank()
            ? repository.findAll().stream()
                .filter(r -> scope.getTenantId().equals(r.getTenantId()) && matchesScope(scope, r))
                .toList()
            : repository.findByTenantIdAndOrderNoOrderByCreatedAtAsc(scope.getTenantId(), orderNo.trim());
        int checked = 0;
        int matched = 0;
        List<Map<String, Object>> discrepancies = new ArrayList<>();
        for (InventoryReservation row : rows) {
            if (!List.of("RESERVED", "CONVERTED", "RELEASED", "EXPIRED").contains(row.getStatus())) continue;
            checked++;
            try {
                Map<String, Object> remote = integrationClient.omsInventoryReservationStatus(scope, row.getReservationNo());
                String remoteStatus = upper(firstNonBlank(text(remote.get("status")), text(remote.get("reservationStatus"))));
                String localStatus = row.getStatus();
                boolean ok = localStatus.equals(remoteStatus)
                    || ("CONVERTED".equals(localStatus) && "CONSUMED".equals(remoteStatus));
                if (ok) {
                    matched++;
                } else {
                    Map<String, Object> diff = new LinkedHashMap<>();
                    diff.put("reservationNo", row.getReservationNo());
                    diff.put("orderNo", row.getOrderNo());
                    diff.put("localStatus", localStatus);
                    diff.put("omsStatus", remoteStatus);
                    diff.put("reason", "STATUS_MISMATCH");
                    discrepancies.add(diff);
                }
            } catch (RuntimeException e) {
                Map<String, Object> diff = new LinkedHashMap<>();
                diff.put("reservationNo", row.getReservationNo());
                diff.put("orderNo", row.getOrderNo());
                diff.put("localStatus", row.getStatus());
                diff.put("reason", "OMS_UNAVAILABLE");
                diff.put("detail", truncate(e.getMessage(), 200));
                discrepancies.add(diff);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("checked", checked);
        out.put("matched", matched);
        out.put("discrepancies", discrepancies);
        out.put("discrepancyCount", discrepancies.size());
        return out;
    }

    private Map<String, Object> view(InventoryReservation r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.getId());
        v.put("reservationNo", r.getReservationNo());
        v.put("orderNo", r.getOrderNo());
        v.put("sku", r.getSku());
        v.put("quantity", r.getQuantity());
        v.put("storeCode", r.getStoreCode());
        v.put("channel", r.getChannel());
        v.put("status", r.getStatus());
        v.put("externalReference", r.getExternalReference());
        v.put("expiresAt", r.getExpiresAt());
        v.put("failureReason", r.getFailureReason());
        v.put("createdAt", r.getCreatedAt());
        v.put("updatedAt", r.getUpdatedAt());
        return v;
    }

    private static boolean requireScope(TransactionScope scope) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage inventory reservations");
        }
        return true;
    }

    private static boolean matchesScope(TransactionScope scope, InventoryReservation r) {
        return scopeMatches(scope.getMaisonId(), r.getMaisonId())
            && scopeMatches(scope.getMarketId(), r.getMarketId())
            && scopeMatches(scope.getSellingEntityId(), r.getSellingEntityId());
    }

    private static boolean scopeMatches(String value, String record) {
        return value == null || value.isBlank() || value.equals(record);
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static String upper(String value) {
        String t = text(value);
        return t == null ? null : t.toUpperCase(Locale.ROOT);
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
