package com.deepcommerce.apps.commerce.fulfillment;

import com.deepcommerce.apps.commerce.notification.OrderNotificationService;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable order fulfillment process manager owned by commerce-runtime.
 *
 * <p>Flow: order accepted (risk PASS) -> inventory reserve -> payment pending ->
 * payment confirmed -> inventory convert -> OMS handoff -> OMS callback -> fulfillment.
 * Each external side effect is routed through ExternalActionLedgerService with an
 * idempotency key; failures are persisted with process status and retryable. Default
 * disabled via ce.order.orchestration.enabled=false.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FulfillmentProcessService {

    private static final List<String> OPEN_STATUSES = List.of(
        "INVENTORY_PENDING", "INVENTORY_FAILED", "PAYMENT_PENDING", "PAYMENT_CONFIRMED",
        "OMS_HANDOFF_PENDING", "OMS_HANDOFF_FAILED", "OMS_HANDOFF_ACCEPTED",
        "FULFILLMENT_IN_PROGRESS");

    private final FulfillmentProcessRepository processRepository;
    private final InventoryReservationService inventoryService;
    private final ExternalActionLedgerService ledgerService;
    private final CommerceIntegrationClient integrationClient;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderOwnershipRepository orderOwnershipRepository;
    private final OrderQuoteLinkRepository orderQuoteLinkRepository;
    private final OrderCallbackEventRepository callbackEventRepository;
    private final CommerceOwnershipOperations ownershipOperations;
    private final OutboxWriter outboxWriter;
    private final TraceService traceService;
    private final ObjectMapper objectMapper;

    @Value("${ce.order.orchestration.enabled:false}")
    private boolean orchestrationEnabled;

    @Value("${ce.order.preorder.ttl-minutes:1440}")
    private long preorderTtlMinutes;

    @Value("${ce.order.carrier-fulfillment.enabled:false}")
    private boolean carrierFulfillmentEnabled;

    @Value("${ce.order.oms-status-query.enabled:false}")
    private boolean omsStatusQueryEnabled;

    @Autowired(required = false)
    private OrderNotificationService orderNotificationService;

    public boolean isEnabled() {
        return orchestrationEnabled;
    }

    public void requireEnabled() {
        if (!orchestrationEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Order fulfillment orchestration is disabled (ce.order.orchestration.enabled=false)");
        }
    }

    public Optional<Map<String, Object>> startForOrder(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        Order order = orderRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        OrderOwnership ownership = orderOwnershipRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        if (!scope.getTenantId().equals(ownership.getTenantId())
            || !scopeMatches(scope.getMaisonId(), ownership.getMaisonId())
            || !scopeMatches(scope.getMarketId(), ownership.getMarketId())
            || !scopeMatches(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current scope: " + orderNo);
        }
        OrderQuoteLink link = orderQuoteLinkRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized).orElse(null);
        return startOrchestration(scope, order, link == null ? null : link.getQuoteNo());
    }

    public Optional<Map<String, Object>> startOrchestration(TransactionScope scope, Order order, String quoteNo) {
        if (!orchestrationEnabled || scope == null || order == null) return Optional.empty();
        if (!"PASS".equalsIgnoreCase(order.getRiskDecision())) {
            return Optional.empty();
        }
        String orderNo = order.getOrderNo();
        FulfillmentProcess existing = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), orderNo).orElse(null);
        if (existing != null) {
            return Optional.of(view(existing, true));
        }
        FulfillmentProcess process = new FulfillmentProcess();
        process.setProcessNo("FP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        process.setTenantId(scope.getTenantId());
        process.setMaisonId(scope.getMaisonId());
        process.setMarketId(scope.getMarketId());
        process.setSellingEntityId(scope.getSellingEntityId());
        process.setOrderNo(orderNo);
        process.setOrderId(order.getId());
        process.setQuoteNo(quoteNo);
        process.setChannel(order.getChannel());
        process.setStoreCode(order.getStoreCode());
        process.setCustomerId(order.getCustomerExternalId() != null ? order.getCustomerExternalId()
            : (order.getCustomerId() == null ? null : String.valueOf(order.getCustomerId())));
        process.setTotalAmount(order.getTotalAmount());
        process.setCurrency(order.getCurrency());
        process.setRiskDecision(order.getRiskDecision());
        process.setShippingAddressJson(order.getShippingAddressJson());
        process.setStatus("INVENTORY_PENDING");
        process.setCurrentStep("INVENTORY_RESERVE");
        process.setRetryCount(0);
        process = processRepository.save(process);
        advanceInventory(scope, process, order);
        return Optional.of(view(processRepository.findById(process.getId()).orElse(process), true));
    }

    public Optional<Map<String, Object>> onOrderPaid(TransactionScope scope, String orderNo,
                                                     String paymentNo, String intentNo) {
        if (!orchestrationEnabled || scope == null || orderNo == null || orderNo.isBlank()) {
            return Optional.empty();
        }
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), orderNo.trim()).orElse(null);
        if (process == null) return Optional.empty();
        if (List.of("FULFILLMENT_COMPLETED", "FULFILLMENT_IN_PROGRESS", "OMS_HANDOFF_ACCEPTED",
            "CANCELLED").contains(process.getStatus())) {
            return Optional.of(view(process, false));
        }
        if (paymentNo != null && !paymentNo.isBlank()) process.setPaymentNo(paymentNo);
        if (intentNo != null && !intentNo.isBlank()) process.setPaymentIntentNo(intentNo);
        process.setStatus("PAYMENT_CONFIRMED");
        process.setCurrentStep("INVENTORY_CONVERT");
        process.setFailureCode(null);
        process.setFailureReason(null);
        process = processRepository.save(process);
        trace(scope, process, "fulfillment-payment-confirmed", "success",
            "Payment confirmed for order " + process.getOrderNo(), Map.of(
                "paymentNo", paymentNo == null ? "" : paymentNo,
                "intentNo", intentNo == null ? "" : intentNo));

        try {
            if (inventoryService.isEnabled()) {
                inventoryService.convertOrder(scope, process.getOrderNo());
            }
        } catch (RuntimeException e) {
            process.setStatus("MANUAL_REVIEW");
            process.setCurrentStep("INVENTORY_CONVERT_RETRY");
            process.setFailureCode("INVENTORY_CONVERT_FAILED");
            process.setFailureReason(truncate(e.getMessage(), 500));
            processRepository.save(process);
            trace(scope, process, "fulfillment-inventory-convert", "failure",
                "Inventory convert failed after payment; manual/retry required: " + e.getMessage(), Map.of());
            return Optional.of(view(process, false));
        }
        process.setCurrentStep("OMS_HANDOFF");
        process.setStatus("OMS_HANDOFF_PENDING");
        process = processRepository.save(process);
        performHandoff(scope, process);
        return Optional.of(view(processRepository.findById(process.getId()).orElse(process), false));
    }

    public Map<String, Object> preorder(TransactionScope scope, String orderNo, Map<String, Object> body,
                                        String idempotencyKey) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        if (List.of("FULFILLMENT_COMPLETED", "CANCELLED").contains(process.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Cannot create preorder for terminal fulfillment: " + process.getStatus());
        }
        if (process.getPreorderNo() != null && List.of("RESERVED", "CONVERTED").contains(process.getPreorderStatus())) {
            return view(process, false);
        }
        Order order = orderRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + normalized));
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        String sku = body == null || body.get("sku") == null ? null : String.valueOf(body.get("sku")).trim();
        OrderItem target = items.stream()
            .filter(i -> sku == null || sku.isBlank() || sku.equals(i.getSkuId()))
            .findFirst()
            .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "No order item matches preorder sku"));
        int quantity = body != null && body.get("quantity") instanceof Number n ? n.intValue() : target.getQty();
        if (quantity <= 0 || quantity > target.getQty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Preorder quantity must be between 1 and order item quantity");
        }
        String key = idempotencyKey == null || idempotencyKey.isBlank()
            ? "oms-preorder:" + normalized + ":" + target.getSkuId() : idempotencyKey.trim();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", normalized);
        payload.put("sku", target.getSkuId());
        payload.put("quantity", quantity);
        payload.put("storeCode", process.getStoreCode());
        payload.put("channel", process.getChannel());
        Map<String, Object> response = ledgerService.execute(scope, process.getProcessNo(), normalized,
            "OMS_PREORDER", key, null, () -> integrationClient.omsPreorder(scope, payload, key));
        process.setPreorderNo(firstNonBlank(text(response.get("preorderNo")),
            text(response.get("externalReference")), "PRE-" + normalized));
        process.setPreorderStatus("RESERVED");
        LocalDateTime expiresAt;
        if (body != null && body.get("expiresInSeconds") instanceof Number n) {
            long seconds = Math.max(n.longValue(), 0);
            expiresAt = LocalDateTime.now().plusSeconds(seconds);
        } else {
            expiresAt = LocalDateTime.now().plusMinutes(Math.max(preorderTtlMinutes, 1));
        }
        process.setPreorderExpiresAt(expiresAt);
        if (List.of("INVENTORY_PENDING", "INVENTORY_FAILED").contains(process.getStatus())) {
            process.setStatus("PREORDER_PENDING");
            process.setCurrentStep("PREORDER_RESERVED");
        }
        process = processRepository.save(process);
        emitOutbox(process, "order.preorder.reserved.v1", Map.of(
            "orderNo", normalized, "processNo", process.getProcessNo(),
            "preorderNo", process.getPreorderNo(), "sku", target.getSkuId(), "quantity", quantity));
        trace(scope, process, "fulfillment-preorder-reserved", "success",
            "Preorder " + process.getPreorderNo() + " reserved for order " + normalized,
            Map.of("preorderNo", process.getPreorderNo()));
        Map<String, Object> out = new LinkedHashMap<>(view(process, false));
        out.put("preorderNo", process.getPreorderNo());
        out.put("preorderStatus", process.getPreorderStatus());
        out.put("preorderExpiresAt", process.getPreorderExpiresAt());
        return out;
    }

    public Map<String, Object> convertPreorder(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        if (process.getPreorderNo() == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Order has no reserved preorder to convert");
        }
        if ("CONVERTED".equals(process.getPreorderStatus()) && "PAYMENT_PENDING".equals(process.getStatus())) {
            return view(process, false);
        }
        if (process.getPreorderExpiresAt() != null && process.getPreorderExpiresAt().isBefore(LocalDateTime.now())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Preorder has expired and cannot be converted");
        }
        Order order = orderRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + normalized));
        advanceInventory(scope, process, order);
        if ("INVENTORY_FAILED".equals(process.getStatus())) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Inventory reservation failed during preorder conversion: " + process.getFailureReason());
        }
        process.setPreorderStatus("CONVERTED");
        process.setCurrentStep("PAYMENT_INTENT");
        process = processRepository.save(process);
        emitOutbox(process, "order.preorder.converted.v1", Map.of(
            "orderNo", normalized, "processNo", process.getProcessNo(),
            "preorderNo", process.getPreorderNo(), "status", process.getStatus()));
        trace(scope, process, "fulfillment-preorder-converted", "success",
            "Preorder " + process.getPreorderNo() + " converted to reserved inventory", Map.of());
        return view(process, false);
    }

    public Map<String, Object> expirePreorder(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        if (!"RESERVED".equals(process.getPreorderStatus()) || process.getPreorderNo() == null) {
            return view(process, false);
        }
        if (process.getPreorderExpiresAt() != null && process.getPreorderExpiresAt().isAfter(LocalDateTime.now())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Preorder is not yet due for expiry: " + process.getPreorderExpiresAt());
        }
        String key = "oms-preorder-cancel:" + normalized;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", normalized);
        payload.put("preorderNo", process.getPreorderNo());
        payload.put("reason", "PREORDER_EXPIRED");
        final String preorderNoFinal = process.getPreorderNo();
        ledgerService.execute(scope, process.getProcessNo(), normalized, "OMS_PREORDER_CANCEL",
            key, null, () -> integrationClient.omsPreorderCancel(scope, preorderNoFinal, payload, key));
        if (inventoryService.isEnabled()) {
            try {
                inventoryService.releaseOrder(scope, normalized, "PREORDER_EXPIRED");
            } catch (RuntimeException e) {
                log.warn("Preorder expiry inventory release failed for {}: {}", normalized, e.getMessage());
            }
        }
        process.setPreorderStatus("EXPIRED");
        process.setStatus("CANCELLED");
        process.setCurrentStep("CANCELLED");
        process.setFailureReason("PREORDER_EXPIRED");
        process = processRepository.save(process);
        Order order = orderRepository.findByOrderNo(normalized).orElse(null);
        if (order != null) {
            order.setStatus("CANCELLED");
            orderRepository.save(order);
        }
        emitOutbox(process, "order.preorder.expired.v1", Map.of(
            "orderNo", normalized, "processNo", process.getProcessNo(), "preorderNo", process.getPreorderNo()));
        trace(scope, process, "fulfillment-preorder-expired", "success",
            "Preorder " + process.getPreorderNo() + " expired and cancelled", Map.of());
        return view(process, false);
    }

    public Map<String, Object> partialCancel(TransactionScope scope, String orderNo, Map<String, Object> body,
                                             String idempotencyKey) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        if (List.of("FULFILLMENT_COMPLETED", "CANCELLED").contains(process.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Cannot partially cancel terminal fulfillment: " + process.getStatus());
        }
        if (body == null || body.get("sku") == null || String.valueOf(body.get("sku")).isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
        }
        String sku = String.valueOf(body.get("sku")).trim();
        int cancelQty = body.get("quantity") instanceof Number n ? n.intValue() : 0;
        if (cancelQty <= 0) throw new DcException(DcErrorCode.INVALID_REQUEST, "quantity must be positive");
        String reason = body.get("reason") == null ? "PARTIAL_CANCEL" : String.valueOf(body.get("reason"));
        Order order = orderRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + normalized));
        OrderItem item = orderItemRepository.findByOrderId(order.getId()).stream()
            .filter(i -> sku.equals(i.getSkuId())).findFirst()
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Order item not found for sku: " + sku));
        if (cancelQty > item.getQty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Cancel quantity exceeds order item quantity " + item.getQty());
        }
        String requestId = idempotencyKey == null || idempotencyKey.isBlank()
            ? "partial-cancel:" + normalized + ":" + sku + ":" + cancelQty + ":" + UUID.randomUUID().toString().substring(0, 8)
            : idempotencyKey.trim();
        String modifyKey = requestId + ":oms";
        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("partialCancel", Map.of("sku", sku, "quantity", cancelQty, "reason", reason));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", normalized);
        payload.put("omsOrderNo", process.getOmsOrderNo());
        payload.put("changes", changes);
        Map<String, Object> modifyResponse = ledgerService.execute(scope, process.getProcessNo(), normalized,
            "OMS_PARTIAL_CANCEL", modifyKey, null,
            () -> integrationClient.omsModify(scope, normalized, payload, modifyKey));
        if (!Boolean.TRUE.equals(modifyResponse.get("idempotentReplay"))) {
            item.setQty(item.getQty() - cancelQty);
            item.setLineTotal(item.getPriceSnapshot() == null ? item.getLineTotal()
                : item.getPriceSnapshot().multiply(BigDecimal.valueOf(item.getQty())));
            orderItemRepository.save(item);
            BigDecimal canceledAmount = item.getPriceSnapshot() == null ? BigDecimal.ZERO
                : item.getPriceSnapshot().multiply(BigDecimal.valueOf(cancelQty));
            if (order.getTotalAmount() != null) {
                order.setTotalAmount(order.getTotalAmount().subtract(canceledAmount).max(BigDecimal.ZERO));
                orderRepository.save(order);
            }
            if (inventoryService.isEnabled()) {
                inventoryService.releasePartial(scope, normalized, sku, cancelQty, reason, requestId);
            }
        }
        trace(scope, process, "fulfillment-partial-cancelled", "success",
            "Partially cancelled " + cancelQty + " of sku " + sku + " on order " + normalized,
            Map.of("sku", sku, "quantity", cancelQty));
        emitOutbox(process, "order.partial-cancelled.v1", Map.of(
            "orderNo", normalized, "processNo", process.getProcessNo(), "sku", sku,
            "quantity", cancelQty, "reason", reason));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("process", view(process, false));
        out.put("orderNo", normalized);
        out.put("sku", sku);
        out.put("cancelledQuantity", cancelQty);
        out.put("remainingItemQuantity", item.getQty());
        out.put("remainingOrderTotal", order.getTotalAmount());
        out.put("omsResponse", modifyResponse);
        out.put("idempotencyKey", requestId);
        return out;
    }

    public Map<String, Object> retry(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), orderNo == null ? "" : orderNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        process.setRetryCount((process.getRetryCount() == null ? 0 : process.getRetryCount()) + 1);
        process.setFailureCode(null);
        process.setFailureReason(null);
        process = processRepository.save(process);
        Order order = orderRepository.findByOrderNo(process.getOrderNo())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found"));
        String status = process.getStatus();
        if (List.of("INVENTORY_PENDING", "INVENTORY_FAILED").contains(status)) {
            advanceInventory(scope, process, order);
        } else if (List.of("INVENTORY_RESERVED", "PAYMENT_PENDING").contains(status)) {
            trace(scope, process, "fulfillment-waiting-payment", "pending",
                "Retry requested while waiting for payment confirmation", Map.of());
        } else {
            if ("OMS_HANDOFF_PENDING".equals(status) || "PAYMENT_CONFIRMED".equals(status)
                || "OMS_HANDOFF_FAILED".equals(status) || "MANUAL_REVIEW".equals(status)) {
                if (inventoryService.isEnabled()) {
                    try {
                        inventoryService.convertOrder(scope, process.getOrderNo());
                    } catch (RuntimeException e) {
                        process.setStatus("MANUAL_REVIEW");
                        process.setCurrentStep("INVENTORY_CONVERT_RETRY");
                        process.setFailureCode("INVENTORY_CONVERT_FAILED");
                        process.setFailureReason(truncate(e.getMessage(), 500));
                        processRepository.save(process);
                        return view(process, false);
                    }
                }
                process.setStatus("OMS_HANDOFF_PENDING");
                process.setCurrentStep("OMS_HANDOFF");
                process = processRepository.save(process);
                performHandoff(scope, process);
            }
        }
        return view(processRepository.findById(process.getId()).orElse(process), true);
    }

    public Map<String, Object> cancel(TransactionScope scope, String orderNo, String reason) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        Order order = orderRepository.findByOrderNo(normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + normalized));
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized).orElse(null);
        if (List.of("FULFILLMENT_COMPLETED", "CANCELLED").contains(process == null ? "" : process.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Order fulfillment is already terminal: " + (process == null ? "NONE" : process.getStatus()));
        }
        if (process != null && process.getOmsOrderNo() != null && !process.getOmsOrderNo().isBlank()) {
            String idempotencyKey = "oms-cancel:" + normalized;
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("orderNo", normalized);
            payload.put("reason", reason == null ? "CANCELLED_BY_OPERATOR" : reason);
            payload.put("omsOrderNo", process.getOmsOrderNo());
            try {
                ledgerService.execute(scope, process.getProcessNo(), normalized, "OMS_CANCEL",
                    idempotencyKey, null, () -> integrationClient.omsCancel(scope, normalized, payload, idempotencyKey));
            } catch (RuntimeException e) {
                process.setStatus("CANCEL_FAILED");
                process.setCurrentStep("OMS_CANCEL_RETRY");
                process.setFailureCode("OMS_CANCEL_FAILED");
                process.setFailureReason(truncate(e.getMessage(), 500));
                processRepository.save(process);
                trace(scope, process, "fulfillment-oms-cancel", "failure",
                    "OMS cancel failed; order left unchanged: " + e.getMessage(), Map.of());
                throw e instanceof DcException dc ? dc : new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OMS cancel failed");
            }
        }
        try {
            if (inventoryService.isEnabled()) {
                inventoryService.releaseOrder(scope, normalized, "ORDER_CANCELLED");
            }
        } catch (RuntimeException e) {
            if (process != null) {
                process.setStatus("MANUAL_REVIEW");
                process.setCurrentStep("INVENTORY_RELEASE_RETRY");
                process.setFailureCode("INVENTORY_RELEASE_FAILED");
                process.setFailureReason(truncate(e.getMessage(), 500));
                processRepository.save(process);
                trace(scope, process, "fulfillment-inventory-release", "failure",
                    "Inventory release failed after cancellation; manual/retry required: " + e.getMessage(), Map.of());
            }
            throw e instanceof DcException dc ? dc : new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Inventory release failed");
        }
        order.setStatus("CANCELLED");
        orderRepository.save(order);
        if (process != null) {
            process.setStatus("CANCELLED");
            process.setCurrentStep("CANCELLED");
            process.setFailureCode(null);
            process.setFailureReason(reason);
            process = processRepository.save(process);
            emitOutbox(process, "order.fulfillment.cancelled.v1", Map.of(
                "orderNo", normalized, "processNo", process.getProcessNo(),
                "status", process.getStatus(), "reason", reason == null ? "" : reason));
            trace(scope, process, "fulfillment-cancelled", "success",
                "Order " + normalized + " cancelled with OMS/inventory compensation", Map.of());
        }
        return process == null ? Map.of("orderNo", normalized, "status", "CANCELLED")
            : view(process, false);
    }

    public Map<String, Object> modify(TransactionScope scope, String orderNo, Map<String, Object> changes,
                                      String idempotencyKey) {
        requireEnabled();
        requireScope(scope);
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND,
                "Fulfillment process not found for order: " + orderNo));
        if (List.of("FULFILLMENT_COMPLETED", "CANCELLED").contains(process.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Cannot modify terminal order fulfillment: " + process.getStatus());
        }
        if (changes == null || changes.isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "changes are required");
        }
        String key = idempotencyKey == null || idempotencyKey.isBlank()
            ? "oms-modify:" + normalized + ":" + hash(changes) : idempotencyKey.trim();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", normalized);
        payload.put("omsOrderNo", process.getOmsOrderNo());
        payload.put("changes", changes);
        Map<String, Object> response = ledgerService.execute(scope, process.getProcessNo(), normalized,
            "OMS_MODIFY", key, null, () -> integrationClient.omsModify(scope, normalized, payload, key));
        if (changes.containsKey("storeCode") && changes.get("storeCode") != null) {
            process.setStoreCode(String.valueOf(changes.get("storeCode")));
            Order order = orderRepository.findByOrderNo(normalized).orElse(null);
            if (order != null) {
                order.setStoreCode(String.valueOf(changes.get("storeCode")));
                orderRepository.save(order);
            }
        }
        process = processRepository.save(process);
        trace(scope, process, "fulfillment-modified", "success",
            "Order " + normalized + " modified via OMS", Map.of("changes", String.valueOf(changes)));
        return Map.of("process", view(process, false), "omsModification", response);
    }

    public Optional<Map<String, Object>> findByOrderNo(TransactionScope scope, String orderNo) {
        requireScope(scope);
        return processRepository.findByTenantIdAndOrderNo(scope.getTenantId(), orderNo == null ? "" : orderNo.trim())
            .filter(p -> matchesScope(scope, p))
            .map(p -> view(p, false));
    }

    public Map<String, Object> listActions(TransactionScope scope, String orderNo) {
        requireScope(scope);
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> actions = ledgerService.listForOrder(scope, orderNo);
        out.put("data", actions);
        out.put("total", actions.size());
        return out;
    }

    public Map<String, Object> callbackEvents(TransactionScope scope, String orderNo) {
        requireScope(scope);
        List<OrderCallbackEvent> events = callbackEventRepository
            .findByTenantIdAndOrderNoOrderByReceivedAtAsc(scope.getTenantId(), orderNo == null ? "" : orderNo.trim());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", events);
        out.put("total", events.size());
        return out;
    }

    public Map<String, Object> handleOmsCallback(TransactionScope scope, String provider, String eventId,
                                                 String externalOrderNo, String orderNo, String externalStatus,
                                                 Map<String, Object> payload, String rawPayloadJson) {
        String normalizedProvider = provider == null || provider.isBlank() ? "default" : provider.trim().toLowerCase(Locale.ROOT);
        String statusUpper = upper(externalStatus);
        String normalizedOrderNo = firstNonBlank(orderNo, externalOrderNo);
        if (normalizedOrderNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback orderNo is required");
        }
        String effectiveEventId = firstNonBlank(eventId, TraceContext.getOrCreate());
        String mappedStatus = mapExternalStatus(statusUpper);
        OrderCallbackEvent existing = callbackEventRepository
            .findByTenantIdAndProviderAndEventId(scope.getTenantId(), normalizedProvider, effectiveEventId)
            .orElse(null);
        if (existing != null) {
            Map<String, Object> replay = new LinkedHashMap<>();
            replay.put("replayed", true);
            replay.put("eventId", effectiveEventId);
            replay.put("orderNo", existing.getOrderNo());
            replay.put("externalStatus", existing.getExternalStatus());
            replay.put("mappedStatus", existing.getMappedStatus());
            replay.put("applied", false);
            replay.put("process", findByOrderNo(scope, existing.getOrderNo()).orElse(null));
            return replay;
        }
        OrderCallbackEvent event = new OrderCallbackEvent();
        event.setTenantId(scope.getTenantId());
        event.setProvider(normalizedProvider);
        event.setEventId(effectiveEventId);
        event.setOrderNo(normalizedOrderNo);
        event.setExternalOrderNo(externalOrderNo);
        event.setExternalStatus(statusUpper);
        event.setMappedStatus(mappedStatus);
        event.setPayloadJson(rawPayloadJson == null ? "{}" : rawPayloadJson);
        event.setTraceId(TraceContext.getTraceId().orElse(null));
        event.setProcessedAt(LocalDateTime.now());

        boolean applied = false;
        FulfillmentProcess process = processRepository
            .findByTenantIdAndOrderNo(scope.getTenantId(), normalizedOrderNo)
            .or(() -> externalOrderNo == null ? Optional.empty()
                : processRepository.findByTenantIdAndOmsOrderNo(scope.getTenantId(), externalOrderNo))
            .orElse(null);
        if (process == null) {
            callbackEventRepository.save(event);
            traceService.record(scope.getTenantId(), normalizedOrderNo, "commerce-runtime", "Fulfillment",
                "oms-callback-unmatched", "unknown",
                "OMS callback received but no fulfillment process matched order", Map.of(
                    "eventId", effectiveEventId, "externalStatus", statusUpper));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("replayed", false);
            out.put("matched", false);
            out.put("eventId", effectiveEventId);
            out.put("orderNo", normalizedOrderNo);
            out.put("externalStatus", statusUpper);
            out.put("mappedStatus", mappedStatus);
            out.put("unknownStatus", "UNKNOWN".equals(mappedStatus));
            out.put("applied", false);
            return out;
        }
        if ("UNKNOWN".equals(mappedStatus)) {
            callbackEventRepository.save(event);
            trace(scope, process, "oms-callback-unknown", "unknown",
                "Unknown OMS status '" + statusUpper + "' stored for review", Map.of(
                    "eventId", effectiveEventId, "externalStatus", statusUpper));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("replayed", false);
            out.put("matched", true);
            out.put("eventId", effectiveEventId);
            out.put("orderNo", process.getOrderNo());
            out.put("externalStatus", statusUpper);
            out.put("mappedStatus", "UNKNOWN");
            out.put("unknownStatus", true);
            out.put("applied", false);
            out.put("process", view(process, false));
            return out;
        }
        // Monotonic process/order state application; terminal states never downgrade.
        int currentRank = processRank(process.getStatus());
        int targetRank = processRank(mappedStatus);
        boolean terminal = List.of("CANCELLED", "FULFILLMENT_COMPLETED").contains(process.getStatus());
        if (!terminal && (targetRank >= currentRank || "CANCELLED".equals(mappedStatus))) {
            process.setStatus(mappedStatus);
            process.setCurrentStep(stepFor(mappedStatus));
            if (mappedStatus.startsWith("OMS_HANDOFF") || mappedStatus.startsWith("FULFILLMENT")) {
                process.setFailureCode(null);
                process.setFailureReason(null);
            }
            String callbackTrackingNo = payload == null ? null : text(payload.get("trackingNo"));
            if (callbackTrackingNo != null) {
                process.setCarrierTrackingNo(callbackTrackingNo);
            }
            processRepository.save(process);
            Order order = orderRepository.findByOrderNo(process.getOrderNo()).orElse(null);
            if (order != null) {
                String targetOrderStatus = mapOrderStatus(mappedStatus, statusUpper);
                if (targetOrderStatus != null && shouldApplyOrderStatus(order.getStatus(), targetOrderStatus)) {
                    order.setStatus(targetOrderStatus);
                    orderRepository.save(order);
                }
                if (orderNotificationService != null) {
                    orderNotificationService.dispatchAfterCommit(scope, order, "FULFILLMENT_" + mappedStatus,
                        "Order " + order.getOrderNo() + " " + mappedStatus,
                        "Order " + order.getOrderNo() + " OMS status: " + statusUpper + " (" + mappedStatus + ")");
                }
            }
            if ("CANCELLED".equals(mappedStatus) && inventoryService.isEnabled()) {
                try {
                    inventoryService.releaseOrder(scope, process.getOrderNo(), "OMS_CALLBACK_CANCELLED");
                } catch (RuntimeException e) {
                    log.warn("Inventory release after OMS cancel callback failed for {}: {}",
                        process.getOrderNo(), e.getMessage());
                }
            }
            emitOutbox(process, "order.oms.status.v1", Map.of(
                "orderNo", process.getOrderNo(), "processNo", process.getProcessNo(),
                "status", mappedStatus, "externalStatus", statusUpper, "eventId", effectiveEventId));
            applied = true;
            trace(scope, process, "oms-callback", "success",
                "OMS callback " + statusUpper + " applied as " + mappedStatus, Map.of(
                    "eventId", effectiveEventId, "externalStatus", statusUpper,
                    "mappedStatus", mappedStatus, "omsOrderNo", process.getOmsOrderNo() == null ? "" : process.getOmsOrderNo()));
        } else {
            trace(scope, process, "oms-callback-ignored", "ignored",
                "OMS callback " + statusUpper + " ignored (monotonic/terminal state " + process.getStatus() + ")",
                Map.of("eventId", effectiveEventId, "externalStatus", statusUpper, "mappedStatus", mappedStatus));
        }
        callbackEventRepository.save(event);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("replayed", false);
        out.put("matched", true);
        out.put("eventId", effectiveEventId);
        out.put("orderNo", process.getOrderNo());
        out.put("externalStatus", statusUpper);
        out.put("mappedStatus", mappedStatus);
        out.put("unknownStatus", false);
        out.put("applied", applied);
        out.put("process", view(process, false));
        return out;
    }

    private void advanceInventory(TransactionScope scope, FulfillmentProcess process, Order order) {
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        List<InventoryReservationService.ReservationItem> reservationItems = new ArrayList<>();
        for (OrderItem item : items) {
            reservationItems.add(new InventoryReservationService.ReservationItem(item.getSkuId(), item.getQty()));
        }
        try {
            List<InventoryReservation> reservations = inventoryService.reserveOrder(scope, process.getOrderNo(),
                reservationItems, process.getStoreCode(), process.getChannel());
            String reservationNo = reservations.stream().map(InventoryReservation::getReservationNo)
                .filter(v -> v != null && !v.isBlank()).findFirst().orElse(null);
            process.setReservationNo(reservationNo);
            process.setStatus("PAYMENT_PENDING");
            process.setCurrentStep("PAYMENT_INTENT");
            process.setFailureCode(null);
            process.setFailureReason(null);
            process = processRepository.save(process);
            emitOutbox(process, "order.fulfillment.inventory-reserved.v1", Map.of(
                "orderNo", process.getOrderNo(), "processNo", process.getProcessNo(),
                "status", process.getStatus(), "reservationNo", reservationNo == null ? "" : reservationNo));
            trace(scope, process, "fulfillment-inventory-reserved", "success",
                "Inventory reserved for order " + process.getOrderNo(), Map.of(
                    "reservationNo", reservationNo == null ? "" : reservationNo));
        } catch (RuntimeException e) {
            process.setStatus("INVENTORY_FAILED");
            process.setCurrentStep("INVENTORY_RESERVE_RETRY");
            process.setFailureCode("INVENTORY_RESERVE_FAILED");
            process.setFailureReason(truncate(e.getMessage(), 500));
            processRepository.save(process);
            trace(scope, process, "fulfillment-inventory-reserve", "failure",
                "Inventory reservation failed: " + e.getMessage(), Map.of());
        }
    }

    private void performHandoff(TransactionScope scope, FulfillmentProcess process) {
        Order order = orderRepository.findByOrderNo(process.getOrderNo()).orElse(null);
        if (order == null) {
            process.setStatus("MANUAL_REVIEW");
            process.setFailureCode("ORDER_NOT_FOUND");
            process.setFailureReason("Order row missing for fulfillment process");
            processRepository.save(process);
            return;
        }
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        List<Map<String, Object>> itemPayloads = new ArrayList<>();
        for (OrderItem item : items) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("sku", item.getSkuId());
            line.put("quantity", item.getQty());
            line.put("unitPrice", item.getPriceSnapshot());
            line.put("lineTotal", item.getLineTotal());
            if (item.getCurrency() != null) line.put("currency", item.getCurrency());
            itemPayloads.add(line);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", process.getOrderNo());
        payload.put("quoteNo", process.getQuoteNo());
        payload.put("channel", process.getChannel());
        payload.put("storeCode", process.getStoreCode());
        payload.put("currency", process.getCurrency());
        payload.put("totalAmount", process.getTotalAmount());
        payload.put("items", itemPayloads);
        if (process.getCustomerId() != null) payload.put("customerId", process.getCustomerId());
        if (process.getPaymentNo() != null) payload.put("paymentNo", process.getPaymentNo());
        String key = "oms-handoff:" + process.getOrderNo();
        try {
            Map<String, Object> response = ledgerService.execute(scope, process.getProcessNo(), process.getOrderNo(),
                "OMS_HANDOFF", key, null, () -> integrationClient.omsHandoff(scope, payload, key));
            process.setOmsOrderNo(firstNonBlank(text(response.get("omsOrderNo")),
                text(response.get("externalOrderReference")), process.getOmsOrderNo()));
            process.setStatus("OMS_HANDOFF_ACCEPTED");
            process.setCurrentStep("AWAITING_FULFILLMENT");
            process.setFailureCode(null);
            process.setFailureReason(null);
            process = processRepository.save(process);
            emitOutbox(process, "order.oms.handoff.accepted.v1", Map.of(
                "orderNo", process.getOrderNo(), "processNo", process.getProcessNo(),
                "status", process.getStatus(), "omsOrderNo", process.getOmsOrderNo() == null ? "" : process.getOmsOrderNo()));
            trace(scope, process, "fulfillment-oms-handoff", "success",
                "Order handed off to OMS " + (process.getOmsOrderNo() == null ? "" : process.getOmsOrderNo()),
                Map.of("omsOrderNo", process.getOmsOrderNo() == null ? "" : process.getOmsOrderNo()));
            if (carrierFulfillmentEnabled) {
                prepareCarrier(scope, process, order);
            }
            if (orderNotificationService != null) {
                orderNotificationService.dispatchAfterCommit(scope, order, "HANDOFF_ACCEPTED",
                    "Order " + order.getOrderNo() + " handed off for fulfillment",
                    "Order " + order.getOrderNo() + " has been handed off to OMS for fulfillment.");
            }
        } catch (RuntimeException e) {
            process.setStatus("OMS_HANDOFF_FAILED");
            process.setCurrentStep("OMS_HANDOFF_RETRY");
            process.setFailureCode("OMS_HANDOFF_FAILED");
            process.setFailureReason(truncate(e.getMessage(), 500));
            processRepository.save(process);
            trace(scope, process, "fulfillment-oms-handoff", "failure",
                "OMS handoff failed; retry/query required: " + e.getMessage(), Map.of());
        }
    }

    public Map<String, Object> retryCarrier(TransactionScope scope, String orderNo) {
        requireEnabled();
        requireScope(scope);
        if (!carrierFulfillmentEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Carrier fulfillment is disabled (ce.order.carrier-fulfillment.enabled=false)");
        }
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository.findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fulfillment process not found for order: " + orderNo));
        Order order = orderRepository.findByOrderNo(normalized).orElse(null);
        prepareCarrier(scope, process, order);
        return view(processRepository.findById(process.getId()).orElse(process), false);
    }

    public Map<String, Object> carrierTrackingStatus(TransactionScope scope, String orderNo) {
        requireScope(scope);
        if (!carrierFulfillmentEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Carrier fulfillment is disabled (ce.order.carrier-fulfillment.enabled=false)");
        }
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository.findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fulfillment process not found for order: " + orderNo));
        if (process.getCarrierTrackingNo() == null || process.getCarrierTrackingNo().isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Order has no carrier tracking number yet");
        }
        Map<String, Object> tracking = integrationClient.carrierTracking(scope, process.getCarrierTrackingNo());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", process.getOrderNo());
        out.put("processNo", process.getProcessNo());
        out.put("bookingNo", process.getCarrierBookingNo());
        out.put("labelNo", process.getCarrierLabelNo());
        out.put("trackingNo", process.getCarrierTrackingNo());
        out.put("carrierStatus", process.getCarrierStatus());
        out.put("liveTracking", tracking);
        out.put("source", "CARRIER_SPOKE");
        return out;
    }

    public Map<String, Object> refreshOmsStatus(TransactionScope scope, String orderNo) {
        requireScope(scope);
        if (!omsStatusQueryEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "OMS status query is disabled (ce.order.oms-status-query.enabled=false)");
        }
        String normalized = orderNo == null ? "" : orderNo.trim();
        FulfillmentProcess process = processRepository.findByTenantIdAndOrderNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fulfillment process not found for order: " + orderNo));
        Map<String, Object> oms = integrationClient.omsStatus(scope, normalized);
        String omsStatus = upper(firstNonBlank(text(oms.get("status")), text(oms.get("orderStatus"))));
        String mapped = mapExternalStatus(omsStatus);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", process.getOrderNo());
        out.put("processNo", process.getProcessNo());
        out.put("localStatus", process.getStatus());
        out.put("localStep", process.getCurrentStep());
        out.put("omsStatus", omsStatus);
        out.put("mappedStatus", mapped);
        out.put("statusMatches", mapped != null && mapped.equals(process.getStatus()));
        out.put("omsOrderNo", process.getOmsOrderNo());
        out.put("source", "OMS_SPOKE");
        out.put("omsResponse", oms);
        out.put("checkedAt", LocalDateTime.now());
        return out;
    }

    private void prepareCarrier(TransactionScope scope, FulfillmentProcess process, Order order) {
        if (!carrierFulfillmentEnabled) return;
        if (process.getCarrierStatus() != null && "BOOKED".equals(process.getCarrierStatus())
            && process.getCarrierBookingNo() != null) {
            return;
        }
        String addressJson = firstNonBlank(process.getShippingAddressJson(),
            order == null ? null : order.getShippingAddressJson());
        if (addressJson == null) {
            process.setCarrierStatus("SKIPPED_NO_ADDRESS");
            process.setCarrierError(null);
            processRepository.save(process);
            trace(scope, process, "fulfillment-carrier", "skipped",
                "Carrier step skipped: order has no shipping address", Map.of());
            return;
        }
        Object address;
        try {
            address = objectMapper.readValue(addressJson, Object.class);
        } catch (Exception e) {
            address = addressJson;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", process.getOrderNo());
        payload.put("address", address);
        if (process.getStoreCode() != null) payload.put("storeCode", process.getStoreCode());
        if (process.getChannel() != null) payload.put("channel", process.getChannel());
        String baseKey = "carrier:" + process.getOrderNo();
        try {
            Map<String, Object> validation = ledgerService.execute(scope, process.getProcessNo(), process.getOrderNo(),
                "CARRIER_ADDRESS_VALIDATE", baseKey + ":address", null,
                () -> integrationClient.carrierValidateAddress(scope, payload, baseKey + ":address"));
            Object validRaw = validation == null ? null : validation.get("valid");
            if (Boolean.FALSE.equals(validRaw) || "false".equalsIgnoreCase(String.valueOf(validRaw))) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Carrier address validation rejected address");
            }
            ledgerService.execute(scope, process.getProcessNo(), process.getOrderNo(),
                "CARRIER_RATES", baseKey + ":rates", null,
                () -> integrationClient.carrierRates(scope, payload, baseKey + ":rates"));
            Map<String, Object> label = ledgerService.execute(scope, process.getProcessNo(), process.getOrderNo(),
                "CARRIER_LABEL", baseKey + ":label", null,
                () -> integrationClient.carrierCreateLabel(scope, payload, baseKey + ":label"));
            process.setCarrierLabelNo(firstNonBlank(text(label.get("labelNo")),
                text(label.get("externalReference")), process.getCarrierLabelNo()));
            process.setCarrierTrackingNo(firstNonBlank(text(label.get("trackingNo")), process.getCarrierTrackingNo()));
            Map<String, Object> pickup = ledgerService.execute(scope, process.getProcessNo(), process.getOrderNo(),
                "CARRIER_PICKUP", baseKey + ":pickup", null,
                () -> integrationClient.carrierPickup(scope, payload, baseKey + ":pickup"));
            process.setCarrierBookingNo(firstNonBlank(text(pickup.get("bookingNo")),
                text(pickup.get("pickupNo")), process.getCarrierBookingNo()));
            process.setCarrierStatus("BOOKED");
            process.setCarrierError(null);
            processRepository.save(process);
            emitOutbox(process, "order.carrier.booked.v1", Map.of(
                "orderNo", process.getOrderNo(), "processNo", process.getProcessNo(),
                "bookingNo", process.getCarrierBookingNo() == null ? "" : process.getCarrierBookingNo(),
                "labelNo", process.getCarrierLabelNo() == null ? "" : process.getCarrierLabelNo(),
                "trackingNo", process.getCarrierTrackingNo() == null ? "" : process.getCarrierTrackingNo()));
            trace(scope, process, "fulfillment-carrier", "success",
                "Carrier label/pickup booked for order " + process.getOrderNo() + " tracking "
                    + (process.getCarrierTrackingNo() == null ? "" : process.getCarrierTrackingNo()),
                Map.of("bookingNo", process.getCarrierBookingNo() == null ? "" : process.getCarrierBookingNo()));
        } catch (RuntimeException e) {
            process.setCarrierStatus("FAILED");
            process.setCarrierError(truncate(e.getMessage(), 500));
            processRepository.save(process);
            trace(scope, process, "fulfillment-carrier", "failure",
                "Carrier preparation failed; OMS handoff remains accepted and carrier retry is required: "
                    + e.getMessage(), Map.of());
        }
    }

    private Map<String, Object> view(FulfillmentProcess p, boolean includeActions) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("processNo", p.getProcessNo());
        v.put("tenantId", p.getTenantId());
        v.put("maisonId", p.getMaisonId());
        v.put("marketId", p.getMarketId());
        v.put("sellingEntityId", p.getSellingEntityId());
        v.put("orderNo", p.getOrderNo());
        v.put("orderId", p.getOrderId());
        v.put("quoteNo", p.getQuoteNo());
        v.put("channel", p.getChannel());
        v.put("storeCode", p.getStoreCode());
        v.put("customerId", p.getCustomerId());
        v.put("totalAmount", p.getTotalAmount());
        v.put("currency", p.getCurrency());
        v.put("riskDecision", p.getRiskDecision());
        v.put("status", p.getStatus());
        v.put("currentStep", p.getCurrentStep());
        v.put("reservationNo", p.getReservationNo());
        v.put("paymentIntentNo", p.getPaymentIntentNo());
        v.put("paymentNo", p.getPaymentNo());
        v.put("omsOrderNo", p.getOmsOrderNo());
        v.put("preorderNo", p.getPreorderNo());
        v.put("preorderStatus", p.getPreorderStatus());
        v.put("preorderExpiresAt", p.getPreorderExpiresAt());
        v.put("carrierBookingNo", p.getCarrierBookingNo());
        v.put("carrierLabelNo", p.getCarrierLabelNo());
        v.put("carrierTrackingNo", p.getCarrierTrackingNo());
        v.put("carrierStatus", p.getCarrierStatus());
        v.put("carrierError", p.getCarrierError());
        v.put("shippingAddressPresent", p.getShippingAddressJson() != null && !p.getShippingAddressJson().isBlank());
        v.put("failureCode", p.getFailureCode());
        v.put("failureReason", p.getFailureReason());
        v.put("retryCount", p.getRetryCount());
        v.put("createdAt", p.getCreatedAt());
        v.put("updatedAt", p.getUpdatedAt());
        if (includeActions) {
            // Caller without scope context gets no ledger leak; actions endpoint exposes ledger separately.
            v.put("actionsAvailable", true);
        }
        return v;
    }

    private void trace(TransactionScope scope, FulfillmentProcess process, String stageKey,
                       String status, String message, Map<String, Object> extra) {
        try {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("orderNo", process.getOrderNo());
            details.put("processNo", process.getProcessNo());
            details.put("status", process.getStatus());
            details.put("currentStep", process.getCurrentStep());
            if (process.getReservationNo() != null) details.put("reservationNo", process.getReservationNo());
            if (process.getPaymentNo() != null) details.put("paymentNo", process.getPaymentNo());
            if (process.getPaymentIntentNo() != null) details.put("intentNo", process.getPaymentIntentNo());
            if (process.getOmsOrderNo() != null) details.put("omsOrderNo", process.getOmsOrderNo());
            if (extra != null) details.putAll(extra);
            traceService.record(scope.getTenantId(), process.getOrderNo(), "commerce-runtime", "Fulfillment",
                stageKey, status, message, details);
        } catch (Exception e) {
            log.warn("Failed to record fulfillment trace for {}: {}", process.getOrderNo(), e.getMessage());
        }
    }

    private void emitOutbox(FulfillmentProcess process, String eventType, Map<String, Object> payload) {
        try {
            outboxWriter.enqueue("order", process.getOrderNo(), eventType,
                objectMapper.writeValueAsString(payload), "order.events");
        } catch (Exception e) {
            log.warn("Failed to enqueue {} for {}: {}", eventType, process.getOrderNo(), e.getMessage());
        }
    }

    private static String mapExternalStatus(String externalStatus) {
        if (externalStatus == null) return "UNKNOWN";
        return switch (externalStatus.toUpperCase(Locale.ROOT)) {
            case "ACCEPTED" -> "OMS_HANDOFF_ACCEPTED";
            case "ALLOCATED", "PICKED", "PACKED", "SHIPPED", "PARTIAL_SHIPPED" -> "FULFILLMENT_IN_PROGRESS";
            case "DELIVERED", "COMPLETED", "FULFILLED" -> "FULFILLMENT_COMPLETED";
            case "CANCELLED", "CANCELED" -> "CANCELLED";
            default -> "UNKNOWN";
        };
    }

    private static String mapOrderStatus(String mappedStatus, String externalStatus) {
        if ("CANCELLED".equals(mappedStatus)) return "CANCELLED";
        if ("FULFILLMENT_IN_PROGRESS".equals(mappedStatus)) {
            if ("SHIPPED".equalsIgnoreCase(externalStatus)) return "SHIPPED";
            if ("PARTIAL_SHIPPED".equalsIgnoreCase(externalStatus)) return "PARTIAL_SHIPPED";
            return "ALLOCATED";
        }
        if ("FULFILLMENT_COMPLETED".equals(mappedStatus)) {
            return List.of("COMPLETED", "FULFILLED").contains(externalStatus) ? "COMPLETED" : "DELIVERED";
        }
        if ("OMS_HANDOFF_ACCEPTED".equals(mappedStatus)) return null;
        return null;
    }

    private static int processRank(String status) {
        if (status == null) return 0;
        return switch (status) {
            case "INVENTORY_PENDING" -> 1;
            case "INVENTORY_FAILED" -> 1;
            case "PAYMENT_PENDING" -> 2;
            case "INVENTORY_RESERVED" -> 2;
            case "PAYMENT_CONFIRMED" -> 3;
            case "OMS_HANDOFF_PENDING" -> 4;
            case "OMS_HANDOFF_FAILED" -> 4;
            case "MANUAL_REVIEW" -> 4;
            case "OMS_HANDOFF_ACCEPTED" -> 5;
            case "FULFILLMENT_IN_PROGRESS" -> 6;
            case "FULFILLMENT_COMPLETED" -> 7;
            case "CANCELLED" -> 99;
            default -> 0;
        };
    }

    private static String stepFor(String mappedStatus) {
        return switch (mappedStatus) {
            case "OMS_HANDOFF_ACCEPTED" -> "AWAITING_FULFILLMENT";
            case "FULFILLMENT_IN_PROGRESS" -> "FULFILLMENT";
            case "FULFILLMENT_COMPLETED" -> "COMPLETED";
            case "CANCELLED" -> "CANCELLED";
            default -> mappedStatus;
        };
    }

    private static boolean shouldApplyOrderStatus(String current, String target) {
        if (target == null) return false;
        if ("CANCELLED".equals(target)) {
            return !List.of("DELIVERED", "COMPLETED", "CANCELLED", "RETURNED").contains(
                current == null ? "" : current.toUpperCase(Locale.ROOT));
        }
        int currentRank = orderRank(current);
        int targetRank = orderRank(target);
        return targetRank >= currentRank;
    }

    private static int orderRank(String status) {
        if (status == null) return 0;
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "DRAFT" -> 1;
            case "CONFIRMED", "PENDING_PAYMENT", "WAITING_CALLBACK" -> 2;
            case "PAID" -> 3;
            case "ALLOCATED", "HANDOFF" -> 4;
            case "SHIPPED", "PARTIAL_SHIPPED" -> 5;
            case "DELIVERED" -> 6;
            case "COMPLETED" -> 7;
            default -> 0;
        };
    }

    private static boolean requireScope(TransactionScope scope) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot manage fulfillment processes");
        }
        return true;
    }

    private static boolean matchesScope(TransactionScope scope, FulfillmentProcess p) {
        return scopeMatches(scope.getMaisonId(), p.getMaisonId())
            && scopeMatches(scope.getMarketId(), p.getMarketId())
            && scopeMatches(scope.getSellingEntityId(), p.getSellingEntityId());
    }

    private static boolean scopeMatches(String value, String record) {
        return value == null || value.isBlank() || value.equals(record);
    }

    private static String hash(Object value) {
        try {
            return sha256Hex(String.valueOf(value));
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String sha256Hex(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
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
