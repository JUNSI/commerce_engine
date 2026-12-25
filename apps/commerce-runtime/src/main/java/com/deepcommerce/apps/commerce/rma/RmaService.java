package com.deepcommerce.apps.commerce.rma;

import com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient;
import com.deepcommerce.apps.commerce.fulfillment.ExternalActionLedgerService;
import com.deepcommerce.apps.commerce.fulfillment.FulfillmentProcessService;
import com.deepcommerce.apps.commerce.fulfillment.InventoryReservationService;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.common.web.client.InternalHttpClient;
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
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Commerce Runtime owned RMA orchestration.
 *
 * <p>RMA lifecycle (create, approve/reject, pickup, receive, inspect, close) is persisted here;
 * refund execution is delegated to Payment Runtime and only reaches REFUNDED when the payment
 * boundary reports a succeeded refund. Every transition is tenant/ownership scoped and emits
 * outbox events plus commercial trace records.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RmaService {

    public record CreateCommand(String orderNo, String returnType, String reason,
                                BigDecimal refundAmount, String currency, String idempotencyKey) {}

    private static final Set<String> ALLOWED_ORDER_STATUSES = Set.of(
        "CONFIRMED", "PAID", "ALLOCATED", "HANDOFF", "SHIPPED", "PARTIAL_SHIPPED", "DELIVERED", "COMPLETED");
    private static final Set<String> OPEN_STATUSES = Set.of(
        "PENDING", "APPROVED", "PICKUP_SCHEDULED", "RECEIVED", "INSPECTED", "REFUND_PENDING", "REFUND_FAILED");

    private final ReturnCaseRepository repository;
    private final OrderRepository orderRepository;
    private final OrderOwnershipRepository orderOwnershipRepository;
    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;
    private final TraceService traceService;

    @Autowired(required = false)
    private CommerceIntegrationClient integrationClient;

    @Autowired(required = false)
    private ExternalActionLedgerService ledgerService;

    @Autowired(required = false)
    private InventoryReservationService inventoryReservationService;

    @Autowired(required = false)
    private OrderItemRepository orderItemRepository;

    @Autowired(required = false)
    private CommerceOwnershipOperations ownershipOperations;

    @Autowired(required = false)
    private FulfillmentProcessService fulfillmentProcessService;

    @Value("${ce.rma.enabled:false}")
    private boolean rmaEnabled;

    @Value("${ce.rma.external-closure-enabled:false}")
    private boolean externalClosureEnabled;

    @Value("${ce.payment.url:http://payment-runtime:8080}")
    private String paymentUrl;

    @Transactional
    public Map<String, Object> create(CreateCommand command) {
        if (!rmaEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "RMA workflow is disabled in this environment (ce.rma.enabled=false)");
        }
        TransactionScope scope = requireScope();
        if (command == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "RMA request is required");
        }
        String orderNo = trimToNull(command.orderNo());
        if (orderNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        String returnType = upper(command.returnType());
        if (returnType == null) returnType = "RETURN";
        if (!List.of("RETURN", "EXCHANGE", "REPAIR").contains(returnType)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "returnType must be RETURN, EXCHANGE or REPAIR");
        }
        String reason = trimToNull(command.reason());
        if (reason == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "reason is required");
        }
        Order order = orderRepository.findByOrderNo(orderNo)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        OrderOwnership ownership = orderOwnershipRepository.findByOrderNo(orderNo)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        requireOwnershipInScope(scope, ownership);
        String status = order.getStatus() == null ? "" : order.getStatus().toUpperCase(Locale.ROOT);
        if (!ALLOWED_ORDER_STATUSES.contains(status)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Order status " + status + " is not eligible for RMA; order must be confirmed or later");
        }
        BigDecimal refundAmount = command.refundAmount() == null
            ? order.getTotalAmount() : command.refundAmount().setScale(2, RoundingMode.HALF_UP);
        if (refundAmount == null || refundAmount.signum() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "refundAmount must be positive");
        }
        if (order.getTotalAmount() != null && refundAmount.compareTo(order.getTotalAmount()) > 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "refundAmount exceeds order total " + order.getTotalAmount().toPlainString());
        }
        String currency = upper(command.currency());
        if (currency == null) currency = order.getCurrency();
        if (currency != null && order.getCurrency() != null && !currency.equalsIgnoreCase(order.getCurrency())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "RMA currency does not match order currency");
        }
        String idempotencyKey = trimToNull(command.idempotencyKey());
        String requestHash = hashRequest(scope.getTenantId(), orderNo, returnType, reason, refundAmount);
        if (idempotencyKey != null) {
            ReturnCase existing = repository
                .findByTenantIdAndIdempotencyKey(scope.getTenantId(), idempotencyKey).orElse(null);
            if (existing != null) {
                if (existing.getRequestHash() != null && !existing.getRequestHash().equals(requestHash)) {
                    throw new DcException(DcErrorCode.CONFLICT,
                        "Idempotency-Key reused with different RMA content");
                }
                return toView(existing);
            }
        }
        List<ReturnCase> existingForOrder = repository
            .findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo);
        boolean hasOpenCase = existingForOrder.stream()
            .anyMatch(c -> OPEN_STATUSES.contains(c.getStatus()));
        if (hasOpenCase) {
            throw new DcException(DcErrorCode.CONFLICT,
                "An open RMA already exists for order " + orderNo);
        }

        ReturnCase rma = new ReturnCase();
        rma.setReturnNo("RMA-" + UUID.randomUUID().toString().replace("-", "")
            .substring(0, 16).toUpperCase(Locale.ROOT));
        rma.setTenantId(scope.getTenantId());
        rma.setMaisonId(ownership.getMaisonId() != null ? ownership.getMaisonId() : scope.getMaisonId());
        rma.setMarketId(ownership.getMarketId() != null ? ownership.getMarketId() : scope.getMarketId());
        rma.setSellingEntityId(ownership.getSellingEntityId() != null
            ? ownership.getSellingEntityId() : scope.getSellingEntityId());
        rma.setOrderNo(orderNo);
        rma.setOrderId(order.getId());
        rma.setCustomerId(order.getCustomerExternalId() != null && !order.getCustomerExternalId().isBlank()
            ? order.getCustomerExternalId()
            : (order.getCustomerId() != null ? String.valueOf(order.getCustomerId()) : null));
        rma.setReturnType(returnType);
        rma.setReason(reason);
        rma.setRefundAmount(refundAmount);
        rma.setCurrency(currency);
        rma.setStatus("PENDING");
        rma.setIdempotencyKey(idempotencyKey);
        rma.setRequestHash(requestHash);
        rma.setCreatedBy(currentSubject());
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.created.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "tenantId", saved.getTenantId(),
            "refundAmount", saved.getRefundAmount(), "currency", saved.getCurrency() == null ? "" : saved.getCurrency()));
        recordTrace(scope, saved, "rma-created", "success",
            "RMA " + saved.getReturnNo() + " registered for order " + saved.getOrderNo());
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> approve(Long id) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!"PENDING".equals(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only PENDING RMA can be approved; current status " + rma.getStatus());
        }
        if (externalClosureEnabled) {
            closeOmsReturn(externalClosureEnabled && integrationClient != null && ledgerService != null,
                scope, rma, rma.getReturnType(), "APPROVE");
        }
        rma.setStatus("APPROVED");
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.approved.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-approved", "success",
            "RMA " + saved.getReturnNo() + " approved"
                + (saved.getOmsReturnNo() != null ? " / OMS " + saved.getOmsReturnNo()
                : saved.getOmsExchangeNo() != null ? " / OMS exchange " + saved.getOmsExchangeNo() : ""));
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> reject(Long id, String reason) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!List.of("PENDING", "APPROVED").contains(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only PENDING or APPROVED RMA can be rejected; current status " + rma.getStatus());
        }
        rma.setStatus("REJECTED");
        if (trimToNull(reason) != null) {
            rma.setInspectorNote(trimToNull(reason));
        }
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.rejected.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-rejected", "failure", "RMA " + saved.getReturnNo() + " rejected");
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> schedulePickup(Long id, String trackingNo) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!"APPROVED".equals(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only APPROVED RMA can schedule pickup; current status " + rma.getStatus());
        }
        String tracking = trimToNull(trackingNo);
        if (tracking == null && !externalClosureEnabled) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "trackingNo is required");
        }
        if (tracking == null) tracking = "PICKUP-" + rma.getReturnNo();
        if (externalClosureEnabled && integrationClient != null && ledgerService != null) {
            String key = "rma-pickup:" + rma.getReturnNo();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("orderNo", rma.getOrderNo());
            payload.put("returnNo", rma.getReturnNo());
            payload.put("trackingNo", tracking);
            payload.put("returnType", rma.getReturnType());
            try {
                Map<String, Object> response = ledgerService.execute(scope, null, rma.getOrderNo(),
                    "CARRIER_RMA_PICKUP", key, null,
                    () -> integrationClient.carrierPickup(scope, payload, key));
                rma.setCarrierBookingNo(firstNonBlank(text(response.get("bookingNo")),
                    text(response.get("pickupNo")), rma.getCarrierBookingNo()));
                String confirmedTracking = firstNonBlank(text(response.get("trackingNo")), tracking);
                rma.setPickupTrackingNo(confirmedTracking);
                rma.setExternalFailureReason(null);
            } catch (RuntimeException e) {
                rma.setExternalFailureReason(truncate(e.getMessage(), 500));
                repository.save(rma);
                recordTrace(scope, rma, "rma-pickup", "failure",
                    "Carrier pickup booking failed: " + e.getMessage());
                if (e instanceof DcException dc) throw dc;
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Carrier pickup booking failed");
            }
        } else {
            rma.setPickupTrackingNo(tracking);
        }
        rma.setStatus("PICKUP_SCHEDULED");
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.pickup-scheduled.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "trackingNo", tracking, "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-pickup", "success",
            "Pickup scheduled for RMA " + saved.getReturnNo() + " tracking " + tracking);
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> receive(Long id) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!List.of("APPROVED", "PICKUP_SCHEDULED").contains(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "RMA cannot be received from status " + rma.getStatus());
        }
        rma.setStatus("RECEIVED");
        rma.setWarehouseReceiptAt(LocalDateTime.now());
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.received.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-received", "success", "RMA " + saved.getReturnNo() + " received at warehouse");
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> inspect(Long id, String result, String note) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!"RECEIVED".equals(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only RECEIVED RMA can be inspected; current status " + rma.getStatus());
        }
        String inspection = upper(result);
        if (inspection == null) inspection = "PASS";
        if (!List.of("PASS", "PARTIAL", "REJECT").contains(inspection)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "result must be PASS, PARTIAL or REJECT");
        }
        rma.setStatus("INSPECTED");
        rma.setInspectionResult(inspection);
        rma.setInspectorNote(trimToNull(note));
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.inspected.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "inspectionResult", inspection, "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-inspected", "success",
            "RMA " + saved.getReturnNo() + " inspected: " + inspection);
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> refund(Long id, String simulateResult, String authorization) {
        if (!rmaEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "RMA workflow is disabled in this environment (ce.rma.enabled=false)");
        }
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (List.of("REFUNDED", "REFUND_PENDING", "REFUND_FAILED").contains(rma.getStatus())) {
            if ("REFUND_FAILED".equals(rma.getStatus())) {
                // retry failed refund attempt through Payment Runtime (same RMA idempotency key)
                return executeRefund(scope, rma, simulateResult, authorization);
            }
            return toView(rma);
        }
        if (!"INSPECTED".equals(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Only INSPECTED RMA can request a refund; current status " + rma.getStatus());
        }
        if ("REJECT".equalsIgnoreCase(rma.getInspectionResult())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Rejected inspection is not eligible for refund; close the RMA instead");
        }
        if (rma.getRefundAmount() == null || rma.getRefundAmount().signum() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "RMA has no positive refund amount");
        }
        return executeRefund(scope, rma, simulateResult, authorization);
    }

    @Transactional
    public Map<String, Object> queryRefund(Long id, String queryResult, String authorization) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!"REFUND_PENDING".equals(rma.getStatus()) || rma.getRefundNo() == null) {
            return toView(rma);
        }
        Map<String, String> headers = scopeHeaders(scope, authorization);
        String url = trimSlash(paymentUrl) + "/api/v1/refunds/"
            + rma.getRefundNo() + "/query";
        Map<String, Object> request = new LinkedHashMap<>();
        if (trimToNull(queryResult) != null) request.put("queryResult", trimToNull(queryResult));
        InternalHttpClient.Response response;
        try {
            response = InternalHttpClient.postJson(url, objectMapper.writeValueAsString(request), headers,
                Duration.ofSeconds(5));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Payment Runtime refund query is unavailable: " + e.getMessage());
        }
        if (response.status() < 200 || response.status() >= 300) {
            throw mapPaymentError(response.status(), response.body());
        }
        applyPaymentRefundResult(scope, rma, parseData(response.body()));
        return toView(rma);
    }

    @Transactional
    public Map<String, Object> close(Long id) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (!List.of("INSPECTED", "REJECTED", "REFUNDED", "REFUND_FAILED").contains(rma.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "RMA cannot be closed from status " + rma.getStatus());
        }
        if (externalClosureEnabled && "REFUNDED".equals(rma.getStatus())
            && "RETURN".equalsIgnoreCase(rma.getReturnType())
            && "FAILED".equalsIgnoreCase(rma.getRestockStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Return restock failed; retry external closure before closing RMA");
        }
        rma.setStatus("CLOSED");
        ReturnCase saved = repository.save(rma);
        enqueue(saved, "order.return.closed.v1", Map.of(
            "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
            "status", saved.getStatus(), "tenantId", saved.getTenantId()));
        recordTrace(scope, saved, "rma-closed", "success", "RMA " + saved.getReturnNo() + " closed");
        return toView(saved);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(int page, int size, String status, String orderNo, String search) {
        TransactionScope scope = requireScope();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Pageable pageable = PageRequest.of(safePage, safeSize);
        String normalizedStatus = upper(status);
        String normalizedOrder = trimToNull(orderNo);
        String normalizedSearch = trimToNull(search);
        String pattern = normalizedSearch == null ? null
            : "%" + normalizedSearch.toLowerCase(Locale.ROOT) + "%";
        Page<ReturnCase> result = repository.searchScoped(
            scope.getTenantId(), blankToNull(scope.getMaisonId()), blankToNull(scope.getMarketId()),
            blankToNull(scope.getSellingEntityId()), normalizedStatus, normalizedOrder, pattern, pageable);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", result.getContent().stream().map(this::toView).toList());
        response.put("total", result.getTotalElements());
        response.put("page", result.getNumber());
        response.put("size", result.getSize());
        response.put("hasNext", result.hasNext());
        response.put("source", "COMMERCE_RUNTIME");
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> byOrder(String orderNo) {
        TransactionScope scope = requireScope();
        String normalized = trimToNull(orderNo);
        if (normalized == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        List<ReturnCase> cases = repository
            .findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), normalized).stream()
            .filter(c -> matchesScope(scope, c))
            .toList();
        return Map.of("data", cases.stream().map(this::toView).toList(),
            "total", cases.size(), "source", "COMMERCE_RUNTIME");
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(String returnNo) {
        TransactionScope scope = requireScope();
        String normalized = trimToNull(returnNo);
        if (normalized == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "returnNo is required");
        }
        ReturnCase rma = repository.findByTenantIdAndReturnNo(scope.getTenantId(), normalized)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "RMA not found: " + normalized));
        if (!matchesScope(scope, rma)) {
            throw new DcException(DcErrorCode.NOT_FOUND, "RMA not found: " + normalized);
        }
        return toView(rma);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        TransactionScope scope = requireScope();
        List<Object[]> rows = repository.summaryScoped(
            scope.getTenantId(), blankToNull(scope.getMaisonId()), blankToNull(scope.getMarketId()),
            blankToNull(scope.getSellingEntityId()));
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Object[] row : rows) {
            if (row[0] != null) {
                counts.put(String.valueOf(row[0]).toUpperCase(Locale.ROOT),
                    row[1] instanceof Number n ? n.longValue() : 0L);
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("pending", counts.getOrDefault("PENDING", 0L));
        summary.put("approved", counts.getOrDefault("APPROVED", 0L));
        summary.put("pickupScheduled", counts.getOrDefault("PICKUP_SCHEDULED", 0L));
        summary.put("received", counts.getOrDefault("RECEIVED", 0L));
        summary.put("inspected", counts.getOrDefault("INSPECTED", 0L));
        summary.put("refundPending", counts.getOrDefault("REFUND_PENDING", 0L));
        summary.put("refundFailed", counts.getOrDefault("REFUND_FAILED", 0L));
        summary.put("refunded", counts.getOrDefault("REFUNDED", 0L));
        summary.put("rejected", counts.getOrDefault("REJECTED", 0L));
        summary.put("closed", counts.getOrDefault("CLOSED", 0L));
        summary.put("source", "COMMERCE_RUNTIME");
        return summary;
    }

    @Transactional
    public Map<String, Object> retryExternal(Long id) {
        requireEnabled();
        TransactionScope scope = requireScope();
        ReturnCase rma = requireCase(scope, id);
        if (externalClosureEnabled && integrationClient != null && ledgerService != null) {
            if (rma.getOmsReturnNo() == null && rma.getOmsExchangeNo() == null
                && List.of("PENDING", "APPROVED").contains(rma.getStatus())) {
                closeOmsReturn(true, scope, rma, rma.getReturnType(), "RETRY");
                rma = repository.save(rma);
            }
            if ("APPROVED".equals(rma.getStatus()) && rma.getCarrierBookingNo() == null && rma.getPickupTrackingNo() != null) {
                return schedulePickup(id, rma.getPickupTrackingNo());
            }
            if ("REFUNDED".equals(rma.getStatus()) && "RETURN".equalsIgnoreCase(rma.getReturnType())
                && ("FAILED".equalsIgnoreCase(rma.getRestockStatus()) || rma.getRestockStatus() == null)) {
                restockReturn(scope, rma);
                rma = repository.save(rma);
            }
        }
        return toView(rma);
    }

    private void closeOmsReturn(boolean enabled, TransactionScope scope, ReturnCase rma,
                               String returnType, String phase) {
        if (!enabled || integrationClient == null || ledgerService == null) return;
        String key = "rma-oms-" + ("EXCHANGE".equalsIgnoreCase(returnType) ? "exchange:" : "return:")
            + rma.getReturnNo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("returnNo", rma.getReturnNo());
        payload.put("orderNo", rma.getOrderNo());
        payload.put("returnType", returnType);
        payload.put("reason", rma.getReason());
        payload.put("refundAmount", rma.getRefundAmount());
        payload.put("currency", rma.getCurrency());
        try {
            Map<String, Object> response = ledgerService.execute(scope, null, rma.getOrderNo(),
                "EXCHANGE".equalsIgnoreCase(returnType) ? "OMS_EXCHANGE" : "OMS_RETURN", key, null,
                () -> "EXCHANGE".equalsIgnoreCase(returnType)
                    ? integrationClient.omsExchange(scope, rma.getOrderNo(), payload, key)
                    : integrationClient.omsReturn(scope, rma.getOrderNo(), payload, key));
            String status = upper(text(response.get("status")));
            rma.setOmsStatus(status == null ? "ACCEPTED" : status);
            if ("EXCHANGE".equalsIgnoreCase(returnType)) {
                rma.setOmsExchangeNo(firstNonBlank(text(response.get("omsExchangeNo")),
                    text(response.get("externalReference")), rma.getOmsExchangeNo()));
                rma.setReplacementOrderNo(firstNonBlank(text(response.get("replacementOrderNo")),
                    rma.getReplacementOrderNo()));
                if (rma.getReplacementOrderNo() != null) {
                    ensureReplacementOrder(scope, rma, rma.getReplacementOrderNo());
                }
            } else {
                rma.setOmsReturnNo(firstNonBlank(text(response.get("omsReturnNo")),
                    text(response.get("externalReference")), rma.getOmsReturnNo()));
            }
            rma.setExternalFailureReason(null);
            recordTrace(scope, rma, "rma-oms-" + ("EXCHANGE".equalsIgnoreCase(returnType) ? "exchange" : "return"),
                "success", "OMS " + returnType + " accepted for RMA " + rma.getReturnNo()
                    + (rma.getOmsReturnNo() != null ? " returnNo=" + rma.getOmsReturnNo()
                    : rma.getOmsExchangeNo() != null ? " exchangeNo=" + rma.getOmsExchangeNo() : ""));
        } catch (RuntimeException e) {
            rma.setExternalFailureReason(truncate(e.getMessage(), 500));
            repository.save(rma);
            recordTrace(scope, rma, "rma-oms-" + ("EXCHANGE".equalsIgnoreCase(returnType) ? "exchange" : "return"),
                "failure", "OMS " + returnType + " failed: " + e.getMessage());
            if (e instanceof DcException dc) throw dc;
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OMS " + returnType + " creation failed");
        }
    }

    private void ensureReplacementOrder(TransactionScope scope, ReturnCase rma, String replacementOrderNo) {
        if (orderRepository == null || orderItemRepository == null || ownershipOperations == null) return;
        if (orderRepository.findByOrderNo(replacementOrderNo).isPresent()) return;
        Order original = orderRepository.findByOrderNo(rma.getOrderNo()).orElse(null);
        if (original == null) return;
        Order replacement = new Order();
        replacement.setOrderNo(replacementOrderNo);
        replacement.setChannel(original.getChannel());
        replacement.setStoreCode(original.getStoreCode());
        replacement.setBoutiqueCode(original.getBoutiqueCode());
        replacement.setCustomerId(original.getCustomerId());
        replacement.setCustomerExternalId(original.getCustomerExternalId());
        replacement.setTotalAmount(original.getTotalAmount());
        replacement.setCurrency(original.getCurrency());
        replacement.setStatus("DRAFT");
        replacement.setDraftOrder(true);
        replacement.setRiskDecision("PASS");
        replacement.setSourceSystem("RMA_EXCHANGE");
        replacement.setPreviousOrderNumber(original.getOrderNo());
        replacement.setReturnNumber(rma.getReturnNo());
        replacement.setOrderType("EXCHANGE");
        Order saved = orderRepository.save(replacement);
        List<OrderItem> originalItems = orderItemRepository.findByOrderId(original.getId());
        for (OrderItem item : originalItems) {
            OrderItem copy = new OrderItem();
            copy.setOrderId(saved.getId());
            copy.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            copy.setSkuId(item.getSkuId());
            copy.setSkuNameSnapshot(item.getSkuNameSnapshot());
            copy.setQty(item.getQty());
            copy.setPriceSnapshot(item.getPriceSnapshot());
            copy.setLineTotal(item.getLineTotal());
            copy.setCurrency(item.getCurrency());
            copy.setPriceSource(item.getPriceSource());
            copy.setPriceVersion(item.getPriceVersion());
            copy.setRoundingMode(item.getRoundingMode());
            orderItemRepository.save(copy);
        }
        ownershipOperations.saveNewOrder(saved.getId(), saved.getOrderNo(), scope);
        if (fulfillmentProcessService != null && fulfillmentProcessService.isEnabled()) {
            try {
                fulfillmentProcessService.startOrchestration(scope, saved, null);
            } catch (RuntimeException e) {
                log.warn("Replacement order {} created but fulfillment orchestration failed: {}",
                    replacementOrderNo, e.getMessage());
            }
        }
        recordTrace(scope, rma, "rma-exchange-order", "success",
            "Replacement order " + replacementOrderNo + " created for exchange RMA " + rma.getReturnNo());
        try {
            outboxWriter.enqueue("order", replacementOrderNo, "order.exchange.created.v1",
                objectMapper.writeValueAsString(Map.of(
                    "orderNo", replacementOrderNo, "previousOrderNo", original.getOrderNo(),
                    "returnNo", rma.getReturnNo(), "tenantId", rma.getTenantId())),
                "order.events");
        } catch (Exception e) {
            log.warn("Failed to enqueue exchange order event for {}: {}", replacementOrderNo, e.getMessage());
        }
    }

    private void restockReturn(TransactionScope scope, ReturnCase rma) {
        if (integrationClient == null || ledgerService == null) return;
        String key = "rma-restock:" + rma.getReturnNo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", rma.getOrderNo());
        payload.put("returnNo", rma.getReturnNo());
        payload.put("returnType", rma.getReturnType());
        payload.put("refundAmount", rma.getRefundAmount());
        try {
            ledgerService.execute(scope, null, rma.getOrderNo(), "OMS_RESTOCK", key, null,
                () -> integrationClient.omsInventoryRestock(scope, payload, key));
            rma.setRestockStatus("RESTOCKED");
            rma.setOmsStatus("CLOSED");
            rma.setExternalFailureReason(null);
            recordTrace(scope, rma, "rma-restock", "success",
                "OMS restock completed for RMA " + rma.getReturnNo());
        } catch (RuntimeException e) {
            rma.setRestockStatus("FAILED");
            rma.setExternalFailureReason(truncate(e.getMessage(), 500));
            recordTrace(scope, rma, "rma-restock", "failure",
                "OMS restock failed; retry external closure: " + e.getMessage());
        }
    }

    private Map<String, Object> executeRefund(TransactionScope scope, ReturnCase rma,
                                              String simulateResult, String authorization) {
        Map<String, String> headers = scopeHeaders(scope, authorization);
        headers.put("Idempotency-Key", "rma-refund:" + rma.getReturnNo());
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("rmaNo", rma.getReturnNo());
        request.put("orderNo", rma.getOrderNo());
        request.put("amount", rma.getRefundAmount());
        if (rma.getCurrency() != null) request.put("currency", rma.getCurrency());
        request.put("reason", rma.getReason() == null ? "RMA " + rma.getReturnNo() : rma.getReason());
        if (trimToNull(simulateResult) != null) request.put("simulateResult", trimToNull(simulateResult));
        String url = trimSlash(paymentUrl) + "/api/v1/refunds";
        InternalHttpClient.Response response;
        try {
            response = InternalHttpClient.postJson(url, objectMapper.writeValueAsString(request), headers,
                Duration.ofSeconds(5));
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Payment Runtime refund execution is unavailable: " + e.getMessage());
        }
        if (response.status() < 200 || response.status() >= 300) {
            throw mapPaymentError(response.status(), response.body());
        }
        JsonNode data = parseData(response.body());
        rma.setRefundNo(text(data, "refundNo"));
        applyPaymentRefundResult(scope, rma, data);
        return toView(rma);
    }

    private void applyPaymentRefundResult(TransactionScope scope, ReturnCase rma, JsonNode refund) {
        String refundStatus = upper(text(refund, "status"));
        if (refundStatus == null) refundStatus = "UNKNOWN";
        String refundNo = text(refund, "refundNo");
        if (refundNo != null) rma.setRefundNo(refundNo);
        rma.setRefundStatus(refundStatus);
        rma.setRefundFailureReason(text(refund, "failureReason"));
        if ("SUCCEEDED".equals(refundStatus)) {
            rma.setStatus("REFUNDED");
            rma.setRefundFailureReason(null);
            if (externalClosureEnabled && integrationClient != null && ledgerService != null
                && !"EXCHANGE".equalsIgnoreCase(rma.getReturnType())) {
                restockReturn(scope, rma);
            }
            ReturnCase saved = repository.save(rma);
            enqueue(saved, "order.return.refunded.v1", Map.of(
                "orderNo", saved.getOrderNo(), "returnNo", saved.getReturnNo(),
                "status", saved.getStatus(), "refundNo", saved.getRefundNo() == null ? "" : saved.getRefundNo(),
                "refundAmount", saved.getRefundAmount(), "tenantId", saved.getTenantId()));
            recordTrace(scope, saved, "rma-refunded", "success",
                "RMA " + saved.getReturnNo() + " refunded via Payment Runtime " + saved.getRefundNo()
                    + (saved.getRestockStatus() == null ? "" : " / restock=" + saved.getRestockStatus()));
        } else if ("FAILED".equals(refundStatus)) {
            rma.setStatus("REFUND_FAILED");
            ReturnCase saved = repository.save(rma);
            recordTrace(scope, saved, "rma-refund-failed", "failure",
                "RMA " + saved.getReturnNo() + " refund failed: " + saved.getRefundFailureReason());
        } else {
            rma.setStatus("REFUND_PENDING");
            ReturnCase saved = repository.save(rma);
            recordTrace(scope, saved, "rma-refund-pending", "unknown",
                "RMA " + saved.getReturnNo() + " refund outcome is " + refundStatus + "; query original refund reference");
        }
    }

    private ReturnCase requireCase(TransactionScope scope, Long id) {
        if (id == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "RMA id is required");
        }
        ReturnCase rma = repository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "RMA not found: " + id));
        if (!scope.getTenantId().equals(rma.getTenantId()) || !matchesScope(scope, rma)) {
            throw new DcException(DcErrorCode.NOT_FOUND, "RMA not found: " + id);
        }
        return rma;
    }


    private void requireEnabled() {
        if (!rmaEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "RMA workflow is disabled in this environment (ce.rma.enabled=false)");
        }
    }

    private TransactionScope requireScope() {
        TransactionScope scope = TransactionScopeContext.require();
        if (scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId().trim())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial RMA workflows");
        }
        return scope;
    }

    private void requireOwnershipInScope(TransactionScope scope, OrderOwnership ownership) {
        if (!scope.getTenantId().equals(ownership.getTenantId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + ownership.getOrderNo());
        }
        if (!scopeMatches(scope.getMaisonId(), ownership.getMaisonId())
            || !scopeMatches(scope.getMarketId(), ownership.getMarketId())
            || !scopeMatches(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + ownership.getOrderNo());
        }
    }

    private boolean matchesScope(TransactionScope scope, ReturnCase rma) {
        return scopeMatches(scope.getMaisonId(), rma.getMaisonId())
            && scopeMatches(scope.getMarketId(), rma.getMarketId())
            && scopeMatches(scope.getSellingEntityId(), rma.getSellingEntityId());
    }

    private static boolean scopeMatches(String scopeValue, String recordValue) {
        if (scopeValue == null || scopeValue.isBlank()) return true;
        return scopeValue.equals(recordValue);
    }

    private Map<String, Object> toView(ReturnCase rma) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", rma.getId());
        view.put("returnNo", rma.getReturnNo());
        view.put("tenantId", rma.getTenantId());
        view.put("orderNo", rma.getOrderNo());
        view.put("orderId", rma.getOrderId());
        view.put("customerId", rma.getCustomerId());
        view.put("returnType", rma.getReturnType());
        view.put("reason", rma.getReason());
        view.put("refundAmount", rma.getRefundAmount());
        view.put("currency", rma.getCurrency());
        view.put("status", rma.getStatus());
        view.put("pickupTrackingNo", rma.getPickupTrackingNo());
        view.put("warehouseReceiptAt", rma.getWarehouseReceiptAt());
        view.put("inspectionResult", rma.getInspectionResult());
        view.put("inspectorNote", rma.getInspectorNote());
        view.put("refundNo", rma.getRefundNo());
        view.put("refundStatus", rma.getRefundStatus());
        view.put("refundFailureReason", rma.getRefundFailureReason());
        view.put("omsReturnNo", rma.getOmsReturnNo());
        view.put("omsExchangeNo", rma.getOmsExchangeNo());
        view.put("replacementOrderNo", rma.getReplacementOrderNo());
        view.put("omsStatus", rma.getOmsStatus());
        view.put("carrierBookingNo", rma.getCarrierBookingNo());
        view.put("restockStatus", rma.getRestockStatus());
        view.put("externalFailureReason", rma.getExternalFailureReason());
        view.put("createdBy", rma.getCreatedBy());
        view.put("createdAt", rma.getCreatedAt());
        view.put("updatedAt", rma.getUpdatedAt());
        view.put("source", "COMMERCE_RUNTIME");
        return view;
    }

    private void enqueue(ReturnCase rma, String eventType, Map<String, Object> payload) {
        try {
            outboxWriter.enqueue("return", rma.getReturnNo(), eventType,
                objectMapper.writeValueAsString(payload), "order.events");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize " + eventType, e);
        }
    }

    private void recordTrace(TransactionScope scope, ReturnCase rma, String stageKey,
                             String status, String message) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("returnNo", rma.getReturnNo());
        details.put("orderNo", rma.getOrderNo());
        details.put("status", rma.getStatus());
        details.put("returnType", rma.getReturnType());
        details.put("refundAmount", rma.getRefundAmount());
        details.put("currency", rma.getCurrency());
        details.put("refundNo", rma.getRefundNo());
        details.put("refundStatus", rma.getRefundStatus());
        traceService.record(scope.getTenantId(), rma.getOrderNo(), "commerce-runtime", "AfterSales",
            stageKey, status, message, details);
    }

    private Map<String, String> scopeHeaders(TransactionScope scope, String authorization) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (authorization != null && !authorization.isBlank()) {
            headers.put("Authorization", authorization);
        }
        headers.put("X-CE-Tenant-Id", scope.getTenantId());
        if (scope.getMaisonId() != null && !scope.getMaisonId().isBlank()) {
            headers.put("X-CE-Maison-Id", scope.getMaisonId());
        }
        if (scope.getMarketId() != null && !scope.getMarketId().isBlank()) {
            headers.put("X-CE-Market-Id", scope.getMarketId());
        }
        if (scope.getSellingEntityId() != null && !scope.getSellingEntityId().isBlank()) {
            headers.put("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
        }
        headers.put("X-Request-Id", com.deepcommerce.platform.trace.TraceContext.getOrCreate());
        return headers;
    }

    private JsonNode parseData(String body) {
        try {
            JsonNode root = objectMapper.readTree(body == null ? "{}" : body);
            JsonNode data = root.has("data") ? root.path("data") : root;
            return data == null || data.isMissingNode() ? objectMapper.createObjectNode() : data;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, "Payment Runtime refund response is invalid");
        }
    }

    private DcException mapPaymentError(int status, String body) {
        String message = "Payment Runtime refund request failed with HTTP " + status;
        try {
            JsonNode root = objectMapper.readTree(body == null ? "{}" : body);
            if (root.hasNonNull("message")) message = root.path("message").asText();
        } catch (Exception ignored) {
            // keep generic status message
        }
        DcErrorCode code = switch (status) {
            case 401 -> DcErrorCode.UNAUTHORIZED;
            case 403 -> DcErrorCode.FORBIDDEN;
            case 404 -> DcErrorCode.NOT_FOUND;
            case 409 -> DcErrorCode.CONFLICT;
            case 400, 422 -> DcErrorCode.INVALID_REQUEST;
            default -> DcErrorCode.DOWNSTREAM_ERROR;
        };
        return new DcException(code, message);
    }

    private String hashRequest(String tenantId, String orderNo, String returnType, String reason, BigDecimal amount) {
        String canonical = String.join("|", tenantId == null ? "" : tenantId,
            orderNo == null ? "" : orderNo, returnType == null ? "" : returnType,
            reason == null ? "" : reason, amount == null ? "" : amount.toPlainString());
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String currentSubject() {
        VerifiedIdentity identity = VerifiedIdentityContext.get().orElse(null);
        return identity == null ? "system" : identity.subject();
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    private static String upper(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String blankToNull(String value) {
        return trimToNull(value);
    }

    private static String trimSlash(String value) {
        return value == null ? "" : value.replaceAll("/+$", "");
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

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
