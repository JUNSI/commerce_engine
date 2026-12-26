package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient;
import com.deepcommerce.apps.commerce.fulfillment.InventoryReservationService;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceiptRepository;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;
import com.deepcommerce.apps.commerce.notification.OrderNotificationService;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.Quote;
import com.deepcommerce.apps.commerce.quote.QuoteLine;
import com.deepcommerce.apps.commerce.quote.QuoteLineRepository;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.apps.commerce.quote.RuntimePolicyService;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.metrics.BusinessSloMetrics;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Trusted order acceptance inside the commerce runtime.
 *
 * <p>Orders bound to a quote are created exclusively from the immutable server-side
 * snapshot; client amounts/currency are validated but never trusted. Risk outcomes are
 * persisted and fail closed: only PASS advances to a normal accepted order, REVIEW and
 * RPC_ERROR remain pending/unaccepted, and REJECT is persisted with the order.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommerceOrderAcceptanceService {

    private static final String COMMAND_TYPE = "CREATE_ORDER";

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CommerceOwnershipOperations ownershipOperations;
    private final ScopedCommandReceiptRepository receipts;
    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;
    private final QuoteRepository quoteRepository;
    private final QuoteLineRepository quoteLineRepository;
    private final OrderQuoteLinkRepository orderQuoteLinkRepository;
    private final TraceService traceService;
    private final RiskGateService riskGateService;
    private final OrderRiskDecisionRepository riskDecisionRepository;
    private final RuntimePolicyService runtimePolicyService;

    @Value("${ce.quote.enforce:false}")
    private boolean quoteEnforce;

    @Value("${ce.order.crm-identity-verify.enabled:false}")
    private boolean crmIdentityVerifyEnabled;

    @Autowired(required = false)
    private InventoryReservationService inventoryReservationService;

    @Autowired(required = false)
    private BusinessSloMetrics businessSloMetrics;

    @Autowired(required = false)
    private CommerceIntegrationClient commerceIntegrationClient;

    @Autowired(required = false)
    private OrderNotificationService orderNotificationService;

    private record LineSpec(String sku, String productName, int quantity, BigDecimal unitPrice,
                            String priceSource, String priceVersion, String roundingMode,
                            String quoteLineId, String checkoutLineId, String masterLineId,
                            String breakdownJson) {}

    @Transactional
    public Order accept(CommerceIdentityVerifier.Caller caller, CheckoutOrderInput input, String idempotencyKey) {
        TransactionScope scope = TransactionScopeContext.require();
        if (!scope.getTenantId().equals(caller.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope does not match authenticated caller");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot accept commercial orders; switch to a Maison workspace");
        }
        if (input == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Order request body is required");
        }
        String quoteNo = trimToNull(input.quoteId());
        if (quoteEnforce && quoteNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "quoteId is required to accept an order");
        }
        if (quoteNo == null) {
            validateInput(input);
        }
        String requestHash = hashRequest(input, quoteNo);
        String normalizedKey = idempotencyKey == null || idempotencyKey.isBlank()
            ? UUID.randomUUID().toString() : idempotencyKey.trim();
        if (normalizedKey.length() > 64) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Idempotency-Key must be at most 64 characters");
        }

        var existing = receipts.findByTenantIdAndCommandIdAndCommandType(
            scope.getTenantId(), normalizedKey, COMMAND_TYPE);
        if (existing.isPresent()) {
            ScopedCommandReceipts receipt = existing.get();
            if (receipt.getRequestHash() != null && !receipt.getRequestHash().equals(requestHash)) {
                throw new DcException(DcErrorCode.CONFLICT, "Idempotency-Key reused with different request content");
            }
            return orderRepository.findByOrderNo(receipt.getOrderNo())
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order for idempotency receipt not found"));
        }

        Quote quote = null;
        List<QuoteLine> quoteLines = List.of();
        List<LineSpec> linesToUse;
        String currency;
        BigDecimal total;
        String channel;
        String storeCode;
        String customerId;
        String cartNo = trimToNull(input.cartId());
        String checkoutCartNo = trimToNull(input.checkoutCartId());
        String policyReleaseId = null;
        String policyVersion = null;

        if (quoteNo != null) {
            quote = quoteRepository.findByTenantIdAndQuoteNoForUpdate(scope.getTenantId(), quoteNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Quote not found: " + quoteNo));
            if (orderQuoteLinkRepository.findByTenantIdAndQuoteNo(scope.getTenantId(), quoteNo).isPresent()) {
                throw new DcException(DcErrorCode.CONFLICT, "Quote has already been consumed by another order");
            }
            if (!"ACTIVE".equalsIgnoreCase(quote.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote is not active: " + quote.getStatus());
            }
            if (quote.getExpiresAt() != null && LocalDateTime.now().isAfter(quote.getExpiresAt())) {
                // Do not rely on a rollback that would erase an EXPIRED marker; expiry is enforced by time.
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote has expired; request a new quote");
            }
            validateQuoteIntegrity(quote);
            runtimePolicyService.verifyPinned(scope, quote.getPolicyReleaseId(), quote.getPolicyVersion(),
                quote.getPolicyManifestJson(), quote.getPolicyManifestSignature());
            quoteLines = quoteLineRepository.findByQuoteId(quote.getId());
            if (quoteLines.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote has no lines");
            }
            validateAgainstQuote(input, quote, quoteLines);
            if (input.totalAmount() != null && input.totalAmount().compareTo(quote.getTotalAmount()) != 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order total does not match quote");
            }
            if (cartNo != null && !cartNo.equals(quote.getCartId())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order cart does not match quote");
            }
            if (checkoutCartNo != null && !checkoutCartNo.equals(quote.getCheckoutCartId())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order checkout cart does not match quote");
            }
            if (cartNo == null) cartNo = trimToNull(quote.getCartId());
            if (checkoutCartNo == null) checkoutCartNo = trimToNull(quote.getCheckoutCartId());
            linesToUse = quoteLines.stream()
                .map(line -> new LineSpec(line.getSku(), line.getProductName(), line.getQuantity(),
                    line.getUnitPrice(), line.getPriceSource(), line.getPriceVersion(), line.getRoundingMode(),
                    line.getLineId(), line.getCheckoutLineId(), line.getMasterLineId(), line.getBreakdownJson()))
                .toList();
            currency = quote.getCurrency();
            total = quote.getTotalAmount().setScale(2, RoundingMode.HALF_UP);
            channel = quote.getChannel() != null ? quote.getChannel() : "WEB";
            storeCode = quote.getStoreCode();
            customerId = quote.getCustomerId();
            policyReleaseId = quote.getPolicyReleaseId();
            policyVersion = quote.getPolicyVersion();
        } else {
            currency = input.currency().trim().toUpperCase();
            total = input.items().stream()
                .map(line -> line.price().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
            if (input.totalAmount() != null && input.totalAmount().compareTo(total) != 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order total does not match order lines");
            }
            channel = input.channel() != null && !input.channel().isBlank() ? input.channel() : "WEB";
            storeCode = input.storeCode();
            customerId = input.customerId();
            linesToUse = input.items().stream()
                .map(line -> new LineSpec(line.sku(), null, line.quantity(), line.price(),
                    "LEGACY_DIRECT_INPUT", null, "HALF_UP", null, null, null, null))
                .toList();
        }

        // A-02: when inventory reservation is enabled, ATP is checked against OMS before any order is created.
        if (inventoryReservationService != null && inventoryReservationService.isEnabled()
            && commerceIntegrationClient != null) {
            for (LineSpec line : linesToUse) {
                Map<String, Object> atp = commerceIntegrationClient.omsInventoryAvailability(scope, line.sku(), storeCode);
                Object available = atp.get("available");
                Object availableQtyRaw = atp.get("availableQty");
                int availableQty = availableQtyRaw instanceof Number n ? n.intValue() : -1;
                if (Boolean.FALSE.equals(available) || (availableQty >= 0 && availableQty < line.quantity())) {
                    throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT,
                        "Insufficient ATP for sku " + line.sku() + " (requested=" + line.quantity()
                            + ", available=" + availableQty + ")");
                }
            }
        }

        boolean crmIdentityVerified = false;
        String crmIdentityId = null;
        String crmIdentityReason = null;
        if (crmIdentityVerifyEnabled) {
            if (commerceIntegrationClient == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "CRM identity verification is enabled but commerce integration client is unavailable");
            }
            if (trimToNull(customerId) == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "customerId is required when CRM identity verification is enabled");
            }
            Map<String, Object> identityPayload = new LinkedHashMap<>();
            identityPayload.put("customerId", customerId.trim());
            identityPayload.put("channel", channel);
            if (storeCode != null) identityPayload.put("storeCode", storeCode);
            Map<String, Object> identityResponse = commerceIntegrationClient.crmIdentityVerify(scope,
                identityPayload, "crm-identity:" + normalizedKey);
            Map<?, ?> identityView = identityResponse;
            Object verifiedRaw = identityView == null ? null : identityView.get("verified");
            if (verifiedRaw == null && identityResponse != null && identityResponse.get("data") instanceof Map<?, ?> nested) {
                identityView = nested;
                verifiedRaw = nested.get("verified");
            }
            if (verifiedRaw == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "CRM identity verification response missing verified flag (fail-closed)");
            }
            boolean verified = Boolean.TRUE.equals(verifiedRaw)
                || "true".equalsIgnoreCase(String.valueOf(verifiedRaw));
            if (!verified) {
                String reason = trimToNull(text(identityView.get("reason")));
                crmIdentityReason = reason == null ? "CRM identity verification rejected" : reason;
                throw new DcException(DcErrorCode.DETECTION_RISK_REJECT,
                    "CRM identity verification failed: " + crmIdentityReason);
            }
            crmIdentityVerified = true;
            crmIdentityId = trimToNull(text(identityView.get("identityId")));
        }

        Order order = new Order();
        order.setOrderNo("ORD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        order.setCustomerId(parseCustomerId(customerId));
        order.setCustomerExternalId(trimToNull(customerId));
        order.setCrmIdentityVerified(crmIdentityVerifyEnabled ? crmIdentityVerified : null);
        order.setCrmIdentityId(crmIdentityId);
        order.setCrmIdentityReason(crmIdentityReason);
        order.setNotificationChannel(trimToNull(input.notificationChannel()));
        order.setNotificationRecipient(trimToNull(input.notificationRecipient()));
        order.setNotificationLocale(trimToNull(input.notificationLocale()));
        order.setShippingAddressJson(trimToNull(input.shippingAddressJson()));
        order.setTotalAmount(total);
        order.setCurrency(currency);
        order.setChannel(channel);
        order.setStoreCode(storeCode);
        order.setStatus("DRAFT");
        order.setDraftOrder(true);
        order.setSourceSystem("COMMERCE_RUNTIME");
        Order saved = orderRepository.save(order);

        final Long persistedOrderId = saved.getId();
        final String persistedCurrency = currency;
        List<OrderItem> items = linesToUse.stream().map(line -> {
            OrderItem item = new OrderItem();
            item.setOrderId(persistedOrderId);
            item.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            item.setSkuId(line.sku());
            item.setSkuNameSnapshot(line.productName());
            item.setQty(line.quantity());
            item.setPriceSnapshot(line.unitPrice());
            item.setLineTotal(line.unitPrice().multiply(BigDecimal.valueOf(line.quantity()))
                .setScale(2, RoundingMode.HALF_UP));
            item.setCurrency(persistedCurrency);
            item.setPriceSource(line.priceSource());
            item.setPriceVersion(line.priceVersion());
            item.setRoundingMode(line.roundingMode());
            item.setQuoteLineId(line.quoteLineId());
            item.setCheckoutLineId(line.checkoutLineId());
            item.setMasterLineId(line.masterLineId());
            item.setBreakdownJson(line.breakdownJson());
            return item;
        }).toList();
        orderItemRepository.saveAll(items);

        RiskGateService.Assessment risk = riskGateService.assess(scope, saved, quoteNo, items);
        OrderRiskDecision riskDecision = new OrderRiskDecision();
        riskDecision.setTenantId(scope.getTenantId());
        riskDecision.setOrderNo(saved.getOrderNo());
        riskDecision.setQuoteNo(quoteNo);
        riskDecision.setDecision(risk.decision());
        riskDecision.setProvider(risk.provider());
        riskDecision.setReason(risk.reason());
        riskDecision.setSimulated(risk.simulated());
        riskDecisionRepository.save(riskDecision);

        String orderStatus = switch (risk.decision()) {
            case RiskGateService.PASS -> "DRAFT";
            case RiskGateService.REVIEW -> "PENDING_REVIEW";
            case RiskGateService.REJECT -> "REJECTED";
            default -> "RISK_UNAVAILABLE";
        };
        saved.setRiskDecision(risk.decision());
        saved.setStatus(orderStatus);
        saved = orderRepository.save(saved);
        ownershipOperations.saveNewOrder(saved.getId(), saved.getOrderNo(), scope);

        ScopedCommandReceipts receipt = new ScopedCommandReceipts();
        receipt.setTenantId(scope.getTenantId());
        receipt.setCommandId(normalizedKey);
        receipt.setCommandType(COMMAND_TYPE);
        receipt.setOrderNo(saved.getOrderNo());
        receipt.setOperatorId(caller.subject());
        receipt.setRequestHash(requestHash);
        receipt.setResult(orderStatus);
        try {
            receipts.saveAndFlush(receipt);
        } catch (DataIntegrityViolationException duplicate) {
            throw new DcException(DcErrorCode.CONFLICT, "Concurrent request with the same Idempotency-Key is in progress");
        }

        if (quote != null) {
            quote.setStatus(RiskGateService.PASS.equals(risk.decision()) ? "CONSUMED"
                : RiskGateService.REVIEW.equals(risk.decision()) ? "PENDING_REVIEW"
                : RiskGateService.REJECT.equals(risk.decision()) ? "REJECTED" : "RISK_UNAVAILABLE");
            quoteRepository.save(quote);
            OrderQuoteLink link = new OrderQuoteLink();
            link.setTenantId(scope.getTenantId());
            link.setOrderId(saved.getId());
            link.setOrderNo(saved.getOrderNo());
            link.setQuoteNo(quoteNo);
            link.setCommandId(normalizedKey);
            link.setCartNo(cartNo);
            link.setCheckoutCartNo(checkoutCartNo);
            orderQuoteLinkRepository.save(link);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", saved.getId());
        payload.put("orderNo", saved.getOrderNo());
        payload.put("tenantId", scope.getTenantId());
        payload.put("status", saved.getStatus());
        payload.put("totalAmount", saved.getTotalAmount());
        payload.put("currency", saved.getCurrency());
        payload.put("riskDecision", risk.decision());
        payload.put("riskProvider", risk.provider());
        payload.put("riskSimulated", risk.simulated());
        payload.put("crmIdentityVerified", crmIdentityVerified);
        if (crmIdentityId != null) payload.put("crmIdentityId", crmIdentityId);
        if (quote != null) {
            payload.put("quoteNo", quote.getQuoteNo());
            payload.put("cartId", cartNo);
            payload.put("checkoutCartId", checkoutCartNo);
            payload.put("policyReleaseId", policyReleaseId);
            payload.put("policyVersion", policyVersion);
            payload.put("quoteContentHash", quote.getContentHash());
        }
        if (RiskGateService.PASS.equals(risk.decision())) {
            try {
                outboxWriter.enqueue("order", saved.getOrderNo(), "order.created.v1",
                    objectMapper.writeValueAsString(payload), "order.events");
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize order created event", e);
            }
        }

        Map<String, Object> traceDetails = new LinkedHashMap<>(payload);
        traceDetails.put("orderId", saved.getId());
        traceDetails.put("commandId", normalizedKey);
        traceDetails.put("riskReason", risk.reason());
        String traceStatus = RiskGateService.PASS.equals(risk.decision()) ? "success"
            : RiskGateService.REVIEW.equals(risk.decision()) ? "pending_review"
            : RiskGateService.REJECT.equals(risk.decision()) ? "rejected" : "risk_unavailable";
        String traceMessage = RiskGateService.PASS.equals(risk.decision())
            ? (quoteNo == null ? "Order accepted from direct input" : "Order accepted from trusted quote")
            : RiskGateService.REVIEW.equals(risk.decision())
            ? "Order pending risk review from " + (quoteNo == null ? "direct input" : "trusted quote")
            : RiskGateService.REJECT.equals(risk.decision())
            ? "Order rejected by risk from " + (quoteNo == null ? "direct input" : "trusted quote")
            : "Order risk unavailable from " + (quoteNo == null ? "direct input" : "trusted quote");
        traceService.record(scope.getTenantId(), saved.getOrderNo(), "commerce-runtime", "Order", "order",
            traceStatus, traceMessage, traceDetails);
        if (businessSloMetrics != null) {
            businessSloMetrics.event("order", RiskGateService.PASS.equals(risk.decision()) ? "accepted" : "risk_" + risk.decision().toLowerCase(java.util.Locale.ROOT));
        }
        if (orderNotificationService != null) {
            String eventType = RiskGateService.PASS.equals(risk.decision()) ? "ACCEPTED"
                : RiskGateService.REVIEW.equals(risk.decision()) ? "PENDING_REVIEW"
                : RiskGateService.REJECT.equals(risk.decision()) ? "REJECTED" : "RISK_UNAVAILABLE";
            orderNotificationService.dispatchAfterCommit(scope, saved, eventType,
                "Order " + saved.getOrderNo() + " " + eventType.toLowerCase(java.util.Locale.ROOT),
                "Order " + saved.getOrderNo() + " status: " + orderStatus);
        }
        log.info("Order {} status={} tenant={} quote={} risk={} crmIdentityVerified={}",
            saved.getOrderNo(), orderStatus, scope.getTenantId(), quoteNo, risk.decision(), crmIdentityVerified);
        return saved;
    }

    public Optional<OrderRiskDecision> findLatestRiskDecision(String tenantId, String orderNo) {
        return riskDecisionRepository.findFirstByTenantIdAndOrderNoOrderByIdDesc(tenantId, orderNo);
    }

    /**
     * Marks a DTC order as PAID after the payment runtime has converged a payment.
     * Idempotent for orders already paid or beyond; marketplace synced orders are read-only.
     */
    @Transactional
    public Map<String, Object> markOrderPaid(TransactionScope scope, String orderNo, String paymentNo, String intentNo) {
        if (scope == null || scope.getTenantId() == null || scope.getTenantId().isBlank()) {
            throw new IllegalStateException("Tenant scope is required");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot mutate commercial orders");
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        Order order = orderRepository.findByOrderNo(orderNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        OrderOwnership ownership = ownershipOperations.findOrderByNumber(order.getOrderNo())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current tenant scope: " + orderNo));
        if (!scope.getTenantId().equals(ownership.getTenantId())
            || !scopeMatches(scope.getMaisonId(), ownership.getMaisonId())
            || !scopeMatches(scope.getMarketId(), ownership.getMarketId())
            || !scopeMatches(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current scope: " + orderNo);
        }
        if (OrderChannelPolicy.isMarketplace(order.getChannel(), order.getSourceSystem())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Marketplace orders are synced read-only; payment state is owned by the marketplace");
        }
        String currentStatus = order.getStatus() == null ? "" : order.getStatus().toUpperCase(java.util.Locale.ROOT);
        if (List.of("PAID", "ALLOCATED", "HANDOFF", "SHIPPED", "PARTIAL_SHIPPED", "DELIVERED",
            "COMPLETED", "FULFILLED", "RETURNING", "RETURNED").contains(currentStatus)) {
            return readOrder(scope, orderNo.trim());
        }
        if (!List.of("DRAFT", "CONFIRMED", "PENDING_PAYMENT", "WAITING_CALLBACK").contains(currentStatus)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Order cannot be marked PAID in status " + order.getStatus());
        }
        order.setStatus("PAID");
        order.setDraftOrder(false);
        Order saved = orderRepository.save(order);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", saved.getOrderNo());
        payload.put("status", saved.getStatus());
        payload.put("tenantId", scope.getTenantId());
        payload.put("paymentNo", paymentNo);
        payload.put("intentNo", intentNo);
        try {
            outboxWriter.enqueue("order", saved.getOrderNo(), "order.paid.v1",
                objectMapper.writeValueAsString(payload), "order.events");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize order paid event", e);
        }
        try {
            traceService.record(scope.getTenantId(), saved.getOrderNo(), "commerce-runtime", "Order",
                "order-paid", "success", "Order marked PAID via payment runtime", payload);
        } catch (Exception e) {
            log.warn("Failed to record order paid trace for {}: {}", saved.getOrderNo(), e.getMessage());
        }
        return readOrder(scope, orderNo.trim());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> readOrder(TransactionScope scope, String orderNo) {
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot read commercial order details");
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        Order order = orderRepository.findByOrderNo(orderNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        OrderOwnership ownership = ownershipOperations.findOrderByNumber(order.getOrderNo())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current tenant scope: " + orderNo));
        if (!scope.getTenantId().equals(ownership.getTenantId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current tenant scope: " + orderNo);
        }
        if (!scopeMatches(scope.getMaisonId(), ownership.getMaisonId())
            || !scopeMatches(scope.getMarketId(), ownership.getMarketId())
            || !scopeMatches(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found in current scope: " + orderNo);
        }
        OrderQuoteLink link = orderQuoteLinkRepository.findByTenantIdAndOrderNo(scope.getTenantId(), order.getOrderNo())
            .orElse(null);
        Quote quote = link == null ? null
            : quoteRepository.findByTenantIdAndQuoteNo(scope.getTenantId(), link.getQuoteNo()).orElse(null);
        Map<String, String> lineCustomizationByQuoteLineId = new LinkedHashMap<>();
        if (quote != null) {
            for (QuoteLine quoteLine : quoteLineRepository.findByQuoteId(quote.getId())) {
                if (quoteLine.getLineId() != null && quoteLine.getCustomizationJson() != null) {
                    lineCustomizationByQuoteLineId.put(quoteLine.getLineId(), quoteLine.getCustomizationJson());
                }
            }
        }
        OrderRiskDecision riskDecision = riskDecisionRepository
            .findFirstByTenantIdAndOrderNoOrderByIdDesc(scope.getTenantId(), order.getOrderNo()).orElse(null);
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderId", order.getId());
        view.put("orderNo", order.getOrderNo());
        view.put("tenantId", scope.getTenantId());
        view.put("status", order.getStatus());
        view.put("channel", order.getChannel());
        view.put("channelGroup", OrderChannelPolicy.channelGroup(order.getChannel(), order.getSourceSystem()));
        view.put("readOnly", OrderChannelPolicy.isMarketplace(order.getChannel(), order.getSourceSystem()));
        view.put("sourceSystem", order.getSourceSystem());
        view.put("storeCode", order.getStoreCode());
        view.put("currency", order.getCurrency());
        view.put("totalAmount", order.getTotalAmount());
        view.put("quoteNo", link == null ? null : link.getQuoteNo());
        view.put("cartId", link == null ? (quote == null ? null : quote.getCartId()) : link.getCartNo());
        view.put("checkoutCartId", link == null ? (quote == null ? null : quote.getCheckoutCartId()) : link.getCheckoutCartNo());
        view.put("policyReleaseId", quote == null ? null : quote.getPolicyReleaseId());
        view.put("policyVersion", quote == null ? null : quote.getPolicyVersion());
        view.put("policyExpiresAt", quote == null ? null : quote.getPolicyExpiresAt());
        view.put("policyVerifiedAt", quote == null ? null : quote.getPolicyVerifiedAt());
        view.put("policySource", quote == null ? null : quote.getPolicySource());
        view.put("priceSource", quote == null ? null : quote.getSource());
        view.put("priceSourceVersion", quote == null ? null : quote.getPriceSourceVersion());
        view.put("roundingMode", quote == null ? null : quote.getRoundingMode());
        view.put("quoteContentHash", quote == null ? null : quote.getContentHash());
        view.put("riskDecision", order.getRiskDecision());
        view.put("riskProvider", riskDecision == null ? null : riskDecision.getProvider());
        view.put("riskReason", riskDecision == null ? null : riskDecision.getReason());
        view.put("riskSimulated", riskDecision == null ? null : riskDecision.getSimulated());
        view.put("crmIdentityVerified", order.getCrmIdentityVerified());
        view.put("crmIdentityId", order.getCrmIdentityId());
        view.put("notificationChannel", order.getNotificationChannel());
        view.put("notificationRecipient", order.getNotificationRecipient() == null ? null : "***");
        view.put("shippingAddressPresent", order.getShippingAddressJson() != null && !order.getShippingAddressJson().isBlank());
        view.put("createdAt", order.getCreatedAt());
        Map<String, String> quoteCustomization = readCustomization(quote == null ? null : quote.getCustomizationJson());
        if (quoteCustomization != null) {
            view.put("customization", quoteCustomization);
        }
        BigDecimal itemsTotal = BigDecimal.ZERO;
        List<Map<String, Object>> itemViews = new java.util.ArrayList<>();
        for (OrderItem item : items) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("lineId", item.getLineId());
            line.put("sku", item.getSkuId());
            line.put("productName", item.getSkuNameSnapshot());
            line.put("quantity", item.getQty());
            line.put("unitPrice", item.getPriceSnapshot());
            line.put("lineTotal", item.getLineTotal());
            line.put("currency", item.getCurrency());
            line.put("priceSource", item.getPriceSource());
            line.put("priceVersion", item.getPriceVersion());
            line.put("roundingMode", item.getRoundingMode());
            line.put("quoteLineId", item.getQuoteLineId());
            line.put("checkoutLineId", item.getCheckoutLineId());
            line.put("masterLineId", item.getMasterLineId());
            line.put("breakdown", item.getBreakdownJson());
            String lineCustomizationJson = item.getQuoteLineId() == null
                ? null : lineCustomizationByQuoteLineId.get(item.getQuoteLineId());
            if (lineCustomizationJson != null) {
                line.put("customization", readCustomization(lineCustomizationJson));
            }
            if (item.getLineTotal() != null) {
                itemsTotal = itemsTotal.add(item.getLineTotal());
            }
            itemViews.add(line);
        }
        view.put("items", itemViews);
        view.put("itemsTotal", itemsTotal.setScale(2, RoundingMode.HALF_UP));
        return view;
    }

    private static boolean scopeMatches(String scopeValue, String recordValue) {
        if (scopeValue == null || scopeValue.isBlank()) {
            return true;
        }
        return scopeValue.equals(recordValue);
    }

    private void validateQuoteIntegrity(Quote quote) {
        if (quote.getSnapshotJson() == null || quote.getContentHash() == null) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote snapshot is incomplete");
        }
        String computed = sha256(quote.getSnapshotJson());
        if (!computed.equals(quote.getContentHash())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote snapshot hash mismatch");
        }
        if (quote.getTotalAmount() == null || quote.getTotalAmount().signum() < 0) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote total is invalid");
        }
    }

    private void validateAgainstQuote(CheckoutOrderInput input, Quote quote, List<QuoteLine> quoteLines) {
        if (input.currency() != null && !input.currency().isBlank()
            && !input.currency().trim().equalsIgnoreCase(quote.getCurrency())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency does not match quote");
        }
        if (input.channel() != null && !input.channel().isBlank()
            && quote.getChannel() != null && !input.channel().equalsIgnoreCase(quote.getChannel())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Channel does not match quote");
        }
        BigDecimal computedTotal = BigDecimal.ZERO;
        for (QuoteLine line : quoteLines) {
            if (line.getCurrency() != null && !line.getCurrency().equalsIgnoreCase(quote.getCurrency())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote line currency mismatch");
            }
            BigDecimal expected = line.getUnitPrice().multiply(BigDecimal.valueOf(line.getQuantity()))
                .setScale(2, RoundingMode.HALF_UP);
            if (line.getLineTotal().compareTo(expected) != 0) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote line total mismatch");
            }
            computedTotal = computedTotal.add(line.getLineTotal());
        }
        if (computedTotal.setScale(2, RoundingMode.HALF_UP)
            .compareTo(quote.getTotalAmount().setScale(2, RoundingMode.HALF_UP)) != 0) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Quote snapshot totals are inconsistent");
        }
        if (input.items() != null && !input.items().isEmpty()) {
            if (input.items().size() != quoteLines.size()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order lines do not match quote");
            }
            Map<String, QuoteLine> bySku = new LinkedHashMap<>();
            for (QuoteLine line : quoteLines) {
                bySku.put(line.getSku(), line);
            }
            for (CheckoutOrderInput.LineItem item : input.items()) {
                QuoteLine quoted = item == null ? null : bySku.get(item.sku());
                if (quoted == null || quoted.getQuantity() != item.quantity()) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Order line quantity/SKU does not match quote");
                }
                if (item.price() != null && item.price().compareTo(quoted.getUnitPrice()) != 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Order line price does not match quote");
                }
                bySku.remove(item.sku());
            }
            if (!bySku.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order lines do not cover quote lines");
            }
        }
    }

    private void validateInput(CheckoutOrderInput input) {
        if (input.items() == null || input.items().isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "At least one order line is required");
        }
        String currency = input.currency() == null ? null : input.currency().trim().toUpperCase();
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "A 3-letter ISO currency is required");
        }
        for (CheckoutOrderInput.LineItem line : input.items()) {
            if (line == null || line.sku() == null || line.sku().isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order line SKU is required");
            }
            if (line.quantity() <= 0 || line.price() == null || line.price().signum() < 0) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Order line quantity and price must be valid");
            }
        }
    }

    private String hashRequest(CheckoutOrderInput input, String quoteNo) {
        try {
            byte[] canonical = objectMapper.writeValueAsString(input).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot hash request", e);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** R2.6 reads persisted quote customization attributes for order-response echo. */
    private Map<String, String> readCustomization(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, String>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read customization", e);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }


    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value);
        return s.isBlank() ? null : s;
    }

    private Long parseCustomerId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            long hash = 0L;
            for (int i = 0; i < raw.trim().length(); i++) {
                hash = 31 * hash + raw.trim().charAt(i);
            }
            return hash;
        }
    }
}
