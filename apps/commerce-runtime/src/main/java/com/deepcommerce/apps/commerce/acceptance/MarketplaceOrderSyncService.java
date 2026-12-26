package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only marketplace order sync into the Commerce Runtime order store. Only
 * marketplace channels/sources are accepted; rows carry sourceSystem=MARKETPLACE_SYNC
 * and are rendered read-only by Admin BFF/Console (confirm/cancel/payment writes are
 * rejected by OrderChannelPolicy on the command endpoints).
 */
@Service
@RequiredArgsConstructor
public class MarketplaceOrderSyncService {

    private static final Set<String> ALLOWED_STATUSES = Set.of(
        "PAID", "SHIPPED", "DELIVERED", "COMPLETED", "CANCELLED", "RETURNING", "RETURNED", "CLOSED");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CommerceOwnershipOperations ownershipOperations;
    private final TraceService traceService;

    @Transactional
    public Map<String, Object> upsert(TransactionScope scope, Map<String, Object> payload) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot sync marketplace orders");
        }
        if (payload == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Marketplace order payload is required");
        }
        String channel = text(payload.get("channel"), "").toLowerCase(Locale.ROOT);
        String sourceSystem = text(payload.get("sourceSystem"), "MARKETPLACE_SYNC").toUpperCase(Locale.ROOT);
        if (!sourceSystem.startsWith("MARKETPLACE") && !sourceSystem.startsWith("TMALL")
            && !sourceSystem.startsWith("EXTERNAL_MARKET")) {
            sourceSystem = "MARKETPLACE_SYNC";
        }
        if (!OrderChannelPolicy.isMarketplaceChannel(channel)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Marketplace sync only accepts marketplace channels (tmall/marketplace2/jd/douyin/pdd); got " + channel);
        }
        String externalOrderId = text(payload.get("externalOrderId"), null);
        String orderNo = text(payload.get("orderNo"), externalOrderId);
        if (orderNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo or externalOrderId is required");
        }
        String rawStatus = text(payload.get("status"), "PAID").toUpperCase(Locale.ROOT);
        String status = switch (rawStatus) {
            case "PAID", "WAIT_SELLER_SEND_GOODS", "WAIT_BUYER_CONFIRM_GOODS" -> "PAID";
            case "SHIPPED", "WAIT_BUYER_CONFIRM_RECEIPT" -> "SHIPPED";
            case "DELIVERED", "TRADE_SUCCESS", "TRADE_FINISHED", "COMPLETED" -> "COMPLETED";
            case "CANCELLED", "TRADE_CLOSED", "CLOSED" -> "CANCELLED";
            case "RETURNING", "RETURNED" -> rawStatus;
            default -> rawStatus;
        };
        if (!ALLOWED_STATUSES.contains(status)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Unsupported marketplace order status: " + rawStatus);
        }
        BigDecimal totalAmount = decimal(payload.get("totalAmount"), "totalAmount");
        if (totalAmount == null && payload.get("amount") != null) {
            totalAmount = decimal(payload.get("amount"), "amount");
        }
        if (totalAmount == null || totalAmount.signum() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Marketplace order amount must be positive");
        }
        String currency = text(payload.get("currency"), "CNY").toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency must be a 3-letter ISO code");
        }

        Order existing = orderRepository.findByOrderNo(orderNo).orElse(null);
        if (existing != null) {
            OrderOwnership ownership = ownershipOperations.findOrderByNumber(orderNo)
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND,
                    "Existing order has no ownership record: " + orderNo));
            if (!scope.getTenantId().equals(ownership.getTenantId())
                || !scopeMatches(scope.getMaisonId(), ownership.getMaisonId())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Marketplace order belongs to another tenant/maison: " + orderNo);
            }
            if (!OrderChannelPolicy.isMarketplace(existing.getChannel(), existing.getSourceSystem())) {
                throw new DcException(DcErrorCode.CONFLICT,
                    "Order " + orderNo + " is a DTC order and cannot be overwritten by marketplace sync");
            }
            boolean updated = false;
            if (!status.equalsIgnoreCase(existing.getStatus())) {
                existing.setStatus(status);
                updated = true;
            }
            if (existing.getExternalOrderNumber() == null || existing.getExternalOrderNumber().isBlank()) {
                existing.setExternalOrderNumber(text(payload.get("externalOrderId"), orderNo));
                updated = true;
            }
            if (updated) {
                orderRepository.save(existing);
                trace(scope, existing, payload, "Marketplace order status updated read-only");
            }
            Map<String, Object> view = view(existing, payload, false, updated);
            view.put("idempotent", !updated);
            return view;
        }

        Order order = new Order();
        String generated = orderNo.length() > 80 ? orderNo.substring(0, 80) : orderNo;
        order.setOrderNo(generated);
        order.setExternalOrderNumber(externalOrderId == null ? generated : externalOrderId);
        order.setChannel(channel);
        order.setStoreCode(text(payload.get("storeCode"), null));
        order.setBoutiqueCode(text(payload.get("boutiqueCode"), null));
        order.setCustomerId(parseLong(payload.get("customerId")));
        order.setCustomerExternalId(text(payload.get("customerExternalId"), null));
        order.setTotalAmount(totalAmount.setScale(2, RoundingMode.HALF_UP));
        order.setCurrency(currency);
        order.setStatus(status);
        order.setDraftOrder(false);
        order.setSourceSystem(sourceSystem);
        order.setOrderType("STANDARD");
        Order saved;
        try {
            saved = orderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException duplicate) {
            Order raced = orderRepository.findByOrderNo(generated)
                .orElseThrow(() -> new DcException(DcErrorCode.CONFLICT, "Concurrent marketplace order sync conflict"));
            return view(raced, payload, false, false);
        }

        List<OrderItem> items = mapItems(payload.get("items"), currency, saved.getId());
        if (!items.isEmpty()) {
            orderItemRepository.saveAll(items);
        }
        ownershipOperations.saveNewOrder(saved.getId(), saved.getOrderNo(), scope);
        trace(scope, saved, payload, "Marketplace order synced read-only from " + channel);
        return view(saved, payload, true, true);
    }

    private List<OrderItem> mapItems(Object rawItems, String currency, Long orderId) {
        List<OrderItem> items = new ArrayList<>();
        if (!(rawItems instanceof List<?> list)) {
            return items;
        }
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> item)) continue;
            String sku = text(item.get("sku"), null);
            if (sku == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Marketplace order item sku is required");
            }
            int qty = item.get("quantity") instanceof Number n ? n.intValue()
                : item.get("qty") instanceof Number n ? n.intValue() : 0;
            if (qty <= 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Marketplace order item quantity must be positive");
            }
            BigDecimal unitPrice = decimal(item.get("unitPrice"), "unitPrice");
            if (unitPrice == null) unitPrice = decimal(item.get("price"), "price");
            if (unitPrice == null || unitPrice.signum() < 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Marketplace order item unitPrice is required");
            }
            OrderItem entity = new OrderItem();
            entity.setOrderId(orderId);
            entity.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            entity.setSkuId(sku);
            entity.setSkuNameSnapshot(text(item.get("name"), "Marketplace item " + sku));
            entity.setQty(qty);
            entity.setPriceSnapshot(unitPrice.setScale(2, RoundingMode.HALF_UP));
            entity.setLineTotal(unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP));
            entity.setCurrency(currency);
            entity.setPriceSource("MARKETPLACE_SYNC");
            entity.setPriceVersion(text(item.get("version"), "sync-v1"));
            entity.setRoundingMode("HALF_UP");
            items.add(entity);
        }
        return items;
    }

    private Map<String, Object> view(Order order, Map<String, Object> payload, boolean created, boolean updated) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", order.getId());
        view.put("orderId", order.getId());
        view.put("orderNo", order.getOrderNo());
        view.put("externalOrderId", order.getExternalOrderNumber());
        view.put("status", order.getStatus());
        view.put("channel", order.getChannel());
        view.put("channelGroup", "MARKETPLACE");
        view.put("sourceSystem", order.getSourceSystem());
        view.put("readOnly", true);
        view.put("totalAmount", order.getTotalAmount());
        view.put("currency", order.getCurrency());
        view.put("storeCode", order.getStoreCode());
        view.put("version", payload == null ? null : payload.get("version"));
        view.put("created", created);
        view.put("updated", updated);
        return view;
    }

    private void trace(TransactionScope scope, Order order, Map<String, Object> payload, String message) {
        try {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("orderNo", order.getOrderNo());
            details.put("status", order.getStatus());
            details.put("channel", order.getChannel());
            details.put("sourceSystem", order.getSourceSystem());
            details.put("externalOrderId", order.getExternalOrderNumber());
            details.put("readOnly", true);
            if (payload != null && payload.get("version") != null) details.put("version", payload.get("version"));
            traceService.record(scope.getTenantId(), order.getOrderNo(), "integration-runtime", "Order",
                "marketplace-sync", "success", message, details);
        } catch (Exception ignored) {
            // trace persistence failure must not fake sync failure after order persisted
        }
    }

    private static BigDecimal decimal(Object raw, String field) {
        if (raw == null) return null;
        try {
            return new BigDecimal(String.valueOf(raw));
        } catch (NumberFormatException e) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, field + " must be a decimal number");
        }
    }

    private static Long parseLong(Object raw) {
        if (raw == null) return null;
        try {
            return Long.valueOf(String.valueOf(raw));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(Object raw, String fallback) {
        if (raw == null) return fallback;
        String trimmed = String.valueOf(raw).trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    private static boolean scopeMatches(String scopeValue, String recordValue) {
        return scopeValue == null || scopeValue.isBlank() || scopeValue.equals(recordValue);
    }
}
