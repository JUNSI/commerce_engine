package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceiptRepository;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.Quote;
import com.deepcommerce.apps.commerce.quote.QuoteLine;
import com.deepcommerce.apps.commerce.quote.QuoteLineRepository;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.UUID;

/**
 * Trusted order acceptance inside the commerce runtime.
 *
 * <p>When a quoteId is supplied (or {@code ce.quote.enforce=true}), the order is created
 * exclusively from the server-side quote snapshot; client-supplied prices/currency are
 * validated and never trusted. Idempotency is tenant-scoped and content-bound.</p>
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

    @Value("${ce.quote.enforce:false}")
    private boolean quoteEnforce;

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
        List<CheckoutOrderInput.LineItem> linesToUse;
        String currency;
        BigDecimal total;
        String channel;
        String storeCode;
        String customerId;
        String policyReleaseId = null;
        String policyVersion = null;

        if (quoteNo != null) {
            quote = quoteRepository.findByTenantIdAndQuoteNo(scope.getTenantId(), quoteNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Quote not found: " + quoteNo));
            if ("CONSUMED".equalsIgnoreCase(quote.getStatus())) {
                if (orderQuoteLinkRepository.findByTenantIdAndQuoteNo(scope.getTenantId(), quoteNo).isPresent()) {
                    throw new DcException(DcErrorCode.CONFLICT, "Quote has already been consumed by another order");
                }
                throw new DcException(DcErrorCode.CONFLICT, "Quote has already been consumed");
            }
            if (!"ACTIVE".equalsIgnoreCase(quote.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote is not active: " + quote.getStatus());
            }
            if (quote.getExpiresAt() != null && LocalDateTime.now().isAfter(quote.getExpiresAt())) {
                quote.setStatus("EXPIRED");
                quoteRepository.save(quote);
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote has expired; request a new quote");
            }
            quoteLines = quoteLineRepository.findByQuoteId(quote.getId());
            if (quoteLines.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Quote has no lines");
            }
            validateAgainstQuote(input, quote, quoteLines);
            linesToUse = quoteLines.stream()
                .map(line -> new CheckoutOrderInput.LineItem(line.getSku(), line.getQuantity(), line.getUnitPrice()))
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
            channel = input.channel() != null && !input.channel().isBlank() ? input.channel() : "WEB";
            storeCode = input.storeCode();
            customerId = input.customerId();
            linesToUse = input.items();
        }

        Order order = new Order();
        order.setOrderNo("ORD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        order.setCustomerId(parseCustomerId(customerId));
        order.setTotalAmount(total);
        order.setCurrency(currency);
        order.setChannel(channel);
        order.setStoreCode(storeCode);
        order.setStatus("DRAFT");
        order.setDraftOrder(true);
        order.setSourceSystem("COMMERCE_RUNTIME");
        Order saved = orderRepository.save(order);

        List<OrderItem> items = linesToUse.stream().map(line -> {
            OrderItem item = new OrderItem();
            item.setOrderId(saved.getId());
            item.setLineId("line-" + UUID.randomUUID().toString().substring(0, 8));
            item.setSkuId(line.sku());
            item.setQty(line.quantity());
            item.setPriceSnapshot(line.price());
            item.setLineTotal(line.price().multiply(BigDecimal.valueOf(line.quantity())));
            item.setCurrency(currency);
            return item;
        }).toList();
        orderItemRepository.saveAll(items);
        ownershipOperations.saveNewOrder(saved.getId(), saved.getOrderNo(), scope);

        ScopedCommandReceipts receipt = new ScopedCommandReceipts();
        receipt.setTenantId(scope.getTenantId());
        receipt.setCommandId(normalizedKey);
        receipt.setCommandType(COMMAND_TYPE);
        receipt.setOrderNo(saved.getOrderNo());
        receipt.setOperatorId(caller.subject());
        receipt.setRequestHash(requestHash);
        receipt.setResult("ACCEPTED");
        try {
            receipts.saveAndFlush(receipt);
        } catch (DataIntegrityViolationException duplicate) {
            throw new DcException(DcErrorCode.CONFLICT, "Concurrent request with the same Idempotency-Key is in progress");
        }

        if (quote != null) {
            quote.setStatus("CONSUMED");
            quoteRepository.save(quote);
            OrderQuoteLink link = new OrderQuoteLink();
            link.setTenantId(scope.getTenantId());
            link.setOrderId(saved.getId());
            link.setOrderNo(saved.getOrderNo());
            link.setQuoteNo(quoteNo);
            link.setCommandId(normalizedKey);
            orderQuoteLinkRepository.save(link);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", saved.getId());
        payload.put("orderNo", saved.getOrderNo());
        payload.put("tenantId", scope.getTenantId());
        payload.put("status", saved.getStatus());
        payload.put("totalAmount", saved.getTotalAmount());
        payload.put("currency", saved.getCurrency());
        if (quote != null) {
            payload.put("quoteNo", quote.getQuoteNo());
            payload.put("policyReleaseId", policyReleaseId);
            payload.put("policyVersion", policyVersion);
        }
        try {
            outboxWriter.enqueue("order", saved.getOrderNo(), "order.created.v1",
                objectMapper.writeValueAsString(payload), "order.events");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize order created event", e);
        }

        Map<String, Object> traceDetails = new LinkedHashMap<>();
        traceDetails.put("orderNo", saved.getOrderNo());
        traceDetails.put("quoteNo", quoteNo);
        traceDetails.put("totalAmount", saved.getTotalAmount());
        traceDetails.put("currency", saved.getCurrency());
        traceDetails.put("policyReleaseId", policyReleaseId);
        traceDetails.put("policyVersion", policyVersion);
        traceDetails.put("orderId", saved.getId());
        traceDetails.put("commandId", normalizedKey);
        traceService.record(scope.getTenantId(), saved.getOrderNo(), "commerce-runtime", "Order", "order",
            "success", "Order accepted from " + (quoteNo == null ? "direct input" : "trusted quote"), traceDetails);
        log.info("Accepted order {} for tenant={} quote={}", saved.getOrderNo(), scope.getTenantId(), quoteNo);
        return saved;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> readOrder(TransactionScope scope, String orderNo) {
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Group workspace cannot read commercial order details");
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "orderNo is required");
        }
        OrderQuoteLink link = orderQuoteLinkRepository.findByTenantIdAndOrderNo(scope.getTenantId(), orderNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND,
                "Order not found in current tenant scope: " + orderNo));
        Order order = orderRepository.findByOrderNo(link.getOrderNo())
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        Quote quote = quoteRepository.findByTenantIdAndQuoteNo(scope.getTenantId(), link.getQuoteNo()).orElse(null);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderId", order.getId());
        view.put("orderNo", order.getOrderNo());
        view.put("tenantId", scope.getTenantId());
        view.put("status", order.getStatus());
        view.put("channel", order.getChannel());
        view.put("storeCode", order.getStoreCode());
        view.put("currency", order.getCurrency());
        view.put("totalAmount", order.getTotalAmount());
        view.put("quoteNo", link.getQuoteNo());
        view.put("policyReleaseId", quote == null ? null : quote.getPolicyReleaseId());
        view.put("policyVersion", quote == null ? null : quote.getPolicyVersion());
        view.put("createdAt", order.getCreatedAt());
        List<Map<String, Object>> itemViews = items.stream().map(item -> {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("lineId", item.getLineId());
            line.put("sku", item.getSkuId());
            line.put("quantity", item.getQty());
            line.put("unitPrice", item.getPriceSnapshot());
            line.put("lineTotal", item.getLineTotal());
            line.put("currency", item.getCurrency());
            return line;
        }).toList();
        view.put("items", itemViews);
        return view;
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

    private Long parseCustomerId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
