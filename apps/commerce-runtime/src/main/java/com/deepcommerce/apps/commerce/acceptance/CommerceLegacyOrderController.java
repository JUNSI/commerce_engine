package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.Quote;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Admin/legacy order command endpoints kept inside Commerce Runtime so the Admin BFF
 * never writes orders in its own database. Every call is tenant/ownership scoped and
 * validated against the owning order state; unsupported or OMS-dependent transitions
 * fail closed instead of faking success.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/orders")
@Profile("commerce-api")
@RequiredArgsConstructor
public class CommerceLegacyOrderController {

    private final CommerceIdentityVerifier identities;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderOwnershipRepository orderOwnershipRepository;
    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;
    private final QuoteRepository quoteRepository;
    private final OrderQuoteLinkRepository orderQuoteLinkRepository;
    private final OrderRiskDecisionRepository riskDecisionRepository;

    private TransactionScope authorize(String authorization) {
        CommerceIdentityVerifier.Caller caller;
        try {
            caller = identities.authenticateService(authorization);
        } catch (IllegalArgumentException e) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, e.getMessage());
        }
        TransactionScope scope = TransactionScopeContext.require();
        if (!scope.getTenantId().equals(caller.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Tenant scope does not match authenticated caller");
        }
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial order commands; switch to a Maison workspace");
        }
        return scope;
    }

    private Order requireScopedOrder(TransactionScope scope, Long id) {
        Order order = orderRepository.findById(id)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + id));
        requireOwnership(scope, order.getOrderNo());
        return order;
    }

    private OrderOwnership requireOwnership(TransactionScope scope, String orderNo) {
        OrderOwnership ownership = orderOwnershipRepository.findByOrderNo(orderNo)
            .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo));
        if (!scope.getTenantId().equals(ownership.getTenantId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo);
        }
        if (!scopeMatches(scope.getMaisonId(), ownership.getMaisonId())
            || !scopeMatches(scope.getMarketId(), ownership.getMarketId())
            || !scopeMatches(scope.getSellingEntityId(), ownership.getSellingEntityId())) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND, "Order not found: " + orderNo);
        }
        return ownership;
    }

    private static boolean scopeMatches(String scopeValue, String recordValue) {
        if (scopeValue == null || scopeValue.isBlank()) return true;
        return scopeValue.equals(recordValue);
    }

    @RequirePermission("oc:order:view")
    @GetMapping
    public ResponseEntity<?> list(@RequestHeader("Authorization") String authorization,
                                  @RequestParam(name = "page", defaultValue = "0") int page,
                                  @RequestParam(name = "size", defaultValue = "10") int size,
                                  @RequestParam(name = "status", required = false) String status,
                                  @RequestParam(name = "search", required = false) String search) {
        try {
            TransactionScope scope = authorize(authorization);
            Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200));
            String normalizedStatus = status == null || status.isBlank() ? null : status.trim();
            String normalizedSearch = search == null || search.isBlank() ? null : "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            Page<Order> visiblePage = normalizedSearch == null
                ? orderRepository.findVisible(
                    scope.getTenantId(), blankToNull(scope.getMaisonId()),
                    blankToNull(scope.getMarketId()), blankToNull(scope.getSellingEntityId()),
                    normalizedStatus, pageable)
                : orderRepository.searchVisible(
                    scope.getTenantId(), blankToNull(scope.getMaisonId()),
                    blankToNull(scope.getMarketId()), blankToNull(scope.getSellingEntityId()),
                    normalizedStatus, normalizedSearch, pageable);
            return ResponseEntity.ok(Result.ok(visiblePage, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }


    @RequirePermission("oc:order:view")
    @GetMapping("/summary")
    public ResponseEntity<?> summary(@RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            String maisonId = blankToNull(scope.getMaisonId());
            String marketId = blankToNull(scope.getMarketId());
            String sellingEntityId = blankToNull(scope.getSellingEntityId());
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("totalOrders", orderRepository.countVisible(
                scope.getTenantId(), maisonId, marketId, sellingEntityId, null, null));
            summary.put("pendingPaymentOrders", orderRepository.countVisible(
                scope.getTenantId(), maisonId, marketId, sellingEntityId, "PENDING_PAYMENT", null));
            long highRisk = 0;
            for (String riskStatus : List.of("RISK_REVIEW", "PENDING_REVIEW", "RISK_UNAVAILABLE")) {
                highRisk += orderRepository.countVisible(
                    scope.getTenantId(), maisonId, marketId, sellingEntityId, riskStatus, null);
            }
            for (String rejectedDecision : List.of("REVIEW_REJECTED", "REJECT", "MANUALREJECT")) {
                highRisk += orderRepository.countVisible(
                    scope.getTenantId(), maisonId, marketId, sellingEntityId, null, rejectedDecision);
            }
            summary.put("highRiskOrders", highRisk);
            return ResponseEntity.ok(Result.ok(summary, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/by-id/{id}")
    public ResponseEntity<?> getById(@PathVariable Long id,
                                     @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
            List<Map<String, Object>> itemViews = new ArrayList<>();
            for (OrderItem item : items) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("id", item.getId());
                line.put("lineId", item.getLineId());
                line.put("sku", item.getSkuId());
                line.put("name", item.getSkuNameSnapshot());
                line.put("quantity", item.getQty());
                line.put("unitPrice", item.getPriceSnapshot());
                line.put("lineTotal", item.getLineTotal());
                line.put("currency", item.getCurrency());
                itemViews.add(line);
            }
            Map<String, Object> view = orderView(order);
            view.put("items", itemViews);
            view.put("itemCount", itemViews.size());
            view.put("history", List.of());
            return ResponseEntity.ok(Result.ok(view, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/confirm")
    @Transactional
    public ResponseEntity<?> confirm(@PathVariable Long id,
                                     @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (OrderChannelPolicy.isMarketplace(order.getChannel(), order.getSourceSystem())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Marketplace orders are synced read-only and cannot be confirmed in Commerce Engine");
            }
            if (!"DRAFT".equals(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Only DRAFT orders can be confirmed; current status " + order.getStatus());
            }
            if (!"PASS".equalsIgnoreCase(order.getRiskDecision())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Risk decision PASS is required before order confirmation");
            }
            order.setStatus("CONFIRMED");
            order.setDraftOrder(false);
            Order saved = orderRepository.save(order);
            enqueue(saved.getOrderNo(), "order.confirmed.v1", Map.of(
                "orderNo", saved.getOrderNo(), "status", saved.getStatus(),
                "tenantId", scope.getTenantId()));
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/cancel")
    @Transactional
    public ResponseEntity<?> cancel(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, String> request,
                                    @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            cancelInternal(scope, order, request == null ? null : request.get("reason"));
            return ResponseEntity.ok(Result.ok(orderView(order), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    private void cancelInternal(TransactionScope scope, Order order, String reason) {
        if (OrderChannelPolicy.isMarketplace(order.getChannel(), order.getSourceSystem())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Marketplace orders are synced read-only and must be cancelled in the marketplace");
        }
        if (isTerminal(order.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Order is already in terminal status " + order.getStatus());
        }
        if ((order.getOmsId() != null && !order.getOmsId().isBlank())
            || "ALLOCATED".equals(order.getStatus()) || "HANDOFF".equals(order.getStatus())
            || "SHIPPED".equals(order.getStatus()) || "DELIVERED".equals(order.getStatus())) {
            // Never report a local cancellation as if OMS confirmed cancellation.
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "OMS cancellation confirmation is required before cancelling an OMS-assigned order; order was not cancelled");
        }
        order.setStatus("CANCELLED");
        order.setDraftOrder(false);
        orderRepository.save(order);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", order.getOrderNo());
        payload.put("status", order.getStatus());
        payload.put("reason", reason);
        payload.put("tenantId", scope.getTenantId());
        enqueue(order.getOrderNo(), "order.cancelled.v1", payload);
    }

    private boolean isTerminal(String status) {
        return "COMPLETED".equals(status) || "CANCELLED".equals(status) || "RETURNED".equals(status)
            || "FULFILLED".equals(status);
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable Long id,
                                 @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            requireScopedOrder(scope, id);
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                "Order payment state is owned by payment runtime; admin cannot mark an order paid directly");
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:risk:handle")
    @PostMapping("/{id}/risk-decision")
    @Transactional
    public ResponseEntity<?> riskDecision(@PathVariable Long id,
                                          @RequestBody Map<String, String> request,
                                          @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            String raw = request.get("decision") == null ? "" : request.get("decision").trim().toUpperCase(Locale.ROOT);
            String decision = switch (raw) {
                case "APPROVE", "ACCEPT", "MANUALACCEPT" -> "PASS";
                case "MANUALREJECT" -> "REJECT";
                case "MANUALREVIEW" -> "REVIEW";
                default -> raw;
            };
            if (!List.of("PASS", "REVIEW", "REJECT").contains(decision)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported risk decision: " + raw);
            }
            String currentStatus = order.getStatus() == null ? "" : order.getStatus().toUpperCase(Locale.ROOT);
            if (List.of("CANCELLED", "COMPLETED", "RETURNED", "FULFILLED").contains(currentStatus)) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Risk decision is not allowed for order in status " + order.getStatus());
            }
            String reason = request.get("reason");
            if ("REJECT".equals(decision) && (reason == null || reason.isBlank())) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "A rejection reason is required");
            }
            order.setRiskDecision(decision);
            order.setRiskReviewer("admin");
            order.setRiskReviewAt(Instant.now());
            if ("REJECT".equals(decision)) {
                cancelInternal(scope, order, reason);
                updateQuoteStatus(scope.getTenantId(), order.getOrderNo(), "REJECTED");
            } else if ("REVIEW".equals(decision)) {
                order.setStatus("RISK_REVIEW");
                orderRepository.save(order);
                updateQuoteStatus(scope.getTenantId(), order.getOrderNo(), "PENDING_REVIEW");
            } else {
                // Manual acceptance releases the risk hold: pending/risk-unavailable orders
                // become payable drafts and the bound quote snapshot is consumed exactly once.
                if (List.of("PENDING_REVIEW", "RISK_REVIEW", "RISK_UNAVAILABLE").contains(currentStatus)) {
                    order.setStatus("DRAFT");
                }
                Order saved = orderRepository.save(order);
                updateQuoteStatus(scope.getTenantId(), saved.getOrderNo(), "CONSUMED");
                OrderRiskDecision fact = new OrderRiskDecision();
                fact.setTenantId(scope.getTenantId());
                fact.setOrderNo(saved.getOrderNo());
                fact.setQuoteNo(resolveQuoteNo(scope.getTenantId(), saved.getOrderNo()));
                fact.setDecision("PASS");
                fact.setProvider("MANUAL_REVIEW");
                fact.setReason(reason);
                fact.setSimulated(false);
                riskDecisionRepository.save(fact);
                enqueue(saved.getOrderNo(), "order.risk.released.v1", Map.of(
                    "orderNo", saved.getOrderNo(), "riskDecision", saved.getRiskDecision()));
            }
            return ResponseEntity.ok(Result.ok(orderView(order), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/hold")
    @Transactional
    public ResponseEntity<?> hold(@PathVariable Long id,
                                  @RequestBody(required = false) Map<String, String> request,
                                  @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            order.setBlockPicking(true);
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/release-hold")
    @Transactional
    public ResponseEntity<?> releaseHold(@PathVariable Long id,
                                         @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            order.setBlockPicking(false);
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/actions")
    @Transactional
    public ResponseEntity<?> actions(@PathVariable Long id,
                                     @RequestBody Map<String, Object> request,
                                     @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            Object raw = request.get("actions");
            if (!(raw instanceof List<?> actions) || actions.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "actions are required");
            }
            for (Object entry : actions) {
                if (!(entry instanceof Map<?, ?> action)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid order action");
                }
                String type = String.valueOf(action.get("action"));
                switch (type) {
                    case "blockPicking" -> order.setBlockPicking(true);
                    case "unblockPicking" -> order.setBlockPicking(false);
                    default -> throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Unsupported order action: " + type);
                }
            }
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/ecom-decision")
    @Transactional
    public ResponseEntity<?> ecomDecision(@PathVariable Long id,
                                          @RequestBody Map<String, String> request,
                                          @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            String decision = request.get("decision");
            if (decision == null || decision.isBlank()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "decision is required");
            }
            if (order.getEcomManagerDecision() != null && !"Pending".equalsIgnoreCase(order.getEcomManagerDecision())) {
                throw new DcException(DcErrorCode.CONFLICT, "ECOM decision already made");
            }
            order.setEcomManagerDecision(decision);
            order.setEcomManagerComment(request.get("comment"));
            order.setEcomManagerValidationDate(Instant.now());
            if ("Rejected".equalsIgnoreCase(decision)) {
                cancelInternal(scope, order, "ECOM rejected: " + request.get("comment"));
            } else {
                orderRepository.save(order);
            }
            return ResponseEntity.ok(Result.ok(orderView(order), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/allocated")
    @Transactional
    public ResponseEntity<?> allocated(@PathVariable Long id,
                                       @RequestHeader("Authorization") String authorization) {
        return transition(id, authorization, List.of("PAID"), "ALLOCATED", "order.allocated.v1");
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/shipped")
    @Transactional
    public ResponseEntity<?> shipped(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, String> request,
                                     @RequestHeader("Authorization") String authorization) {
        return transition(id, authorization, List.of("ALLOCATED", "HANDOFF"), "SHIPPED", "order.shipped.v1");
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/delivered")
    @Transactional
    public ResponseEntity<?> delivered(@PathVariable Long id,
                                       @RequestHeader("Authorization") String authorization) {
        return transition(id, authorization, List.of("SHIPPED", "PARTIAL_SHIPPED"), "DELIVERED", "order.delivered.v1");
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/completed")
    @Transactional
    public ResponseEntity<?> completed(@PathVariable Long id,
                                       @RequestHeader("Authorization") String authorization) {
        return transition(id, authorization, List.of("DELIVERED"), "COMPLETED", "order.completed.v1");
    }

    private ResponseEntity<?> transition(Long id, String authorization, List<String> fromStatuses,
                                         String target, String eventType) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (!fromStatuses.contains(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Order cannot transition from " + order.getStatus() + " to " + target);
            }
            order.setStatus(target);
            Order saved = orderRepository.save(order);
            enqueue(saved.getOrderNo(), eventType, Map.of(
                "orderNo", saved.getOrderNo(), "status", saved.getStatus(),
                "tenantId", scope.getTenantId()));
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/returns")
    @Transactional
    public ResponseEntity<?> createReturn(@PathVariable Long id,
                                          @RequestBody(required = false) Map<String, Object> request,
                                          @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (!List.of("DELIVERED", "COMPLETED").contains(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Only DELIVERED or COMPLETED orders can be returned");
            }
            order.setStatus("RETURNING");
            order.setReturnNumber("RET" + java.util.UUID.randomUUID().toString().replace("-", "")
                .substring(0, 10).toUpperCase(Locale.ROOT));
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/returns/{id}/audit")
    @Transactional
    public ResponseEntity<?> auditReturn(@PathVariable Long id,
                                         @RequestBody Map<String, String> request,
                                         @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (!"RETURNING".equals(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order is not in RETURNING status");
            }
            String decision = request.get("decision");
            if ("approved".equalsIgnoreCase(decision)) {
                order.setStatus("RETURNED");
            } else if ("rejected".equalsIgnoreCase(decision)) {
                order.setStatus("COMPLETED");
            } else {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported return audit decision");
            }
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/returns/{id}/reset")
    @Transactional
    public ResponseEntity<?> resetReturn(@PathVariable Long id,
                                         @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (!"RETURNING".equals(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order is not in RETURNING status");
            }
            order.setReturnNumber(null);
            order.setStatus("COMPLETED");
            Order saved = orderRepository.save(order);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/{id}/replacement/eligible")
    public ResponseEntity<?> replacementEligible(@PathVariable Long id,
                                                 @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            boolean eligible = List.of("DELIVERED", "COMPLETED").contains(order.getStatus());
            return ResponseEntity.ok(Result.ok(Map.of(
                "orderNo", order.getOrderNo(),
                "eligible", eligible,
                "reason", eligible ? "OK" : "Order not delivered yet"), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/replacement")
    @Transactional
    public ResponseEntity<?> replacement(@PathVariable Long id,
                                         @RequestBody(required = false) Map<String, Object> request,
                                         @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order original = requireScopedOrder(scope, id);
            if (!List.of("DELIVERED", "COMPLETED").contains(original.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order not eligible for replacement");
            }
            Order replacement = new Order();
            replacement.setOrderNo("REP" + java.util.UUID.randomUUID().toString().replace("-", "")
                .substring(0, 16).toUpperCase(Locale.ROOT));
            replacement.setCustomerId(original.getCustomerId());
            replacement.setTotalAmount(java.math.BigDecimal.ZERO);
            replacement.setCurrency(original.getCurrency());
            replacement.setChannel(original.getChannel());
            replacement.setStatus("DRAFT");
            replacement.setDraftOrder(true);
            replacement.setPreviousOrderNumber(original.getOrderNo());
            replacement.setSourceSystem("COMMERCE_RUNTIME");
            Order saved = orderRepository.save(replacement);
            OrderOwnership ownership = new OrderOwnership();
            ownership.setOrderId(saved.getId());
            ownership.setOrderNo(saved.getOrderNo());
            ownership.setTenantId(scope.getTenantId());
            ownership.setMaisonId(scope.getMaisonId());
            ownership.setMarketId(scope.getMarketId());
            ownership.setSellingEntityId(scope.getSellingEntityId());
            orderOwnershipRepository.save(ownership);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/staged-edit")
    public ResponseEntity<?> stagedEdit(@PathVariable Long id,
                                        @RequestBody Map<String, Object> request,
                                        @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order order = requireScopedOrder(scope, id);
            if (!"DRAFT".equals(order.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Only DRAFT orders can be staged-edited");
            }
            Object raw = request == null ? null : request.get("edits");
            if (!(raw instanceof List<?> edits) || edits.isEmpty()) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "edits are required");
            }
            for (Object entry : edits) {
                if (!(entry instanceof Map<?, ?> edit)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Invalid edit entry");
                }
                String type = String.valueOf(edit.get("type"));
                if ("setComment".equals(type)) {
                    // comment not persisted on Order; acknowledge only supported storage? reject to avoid fake success.
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Order comments are not supported in staged-edit");
                }
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported staged edit: " + type);
            }
            return ResponseEntity.ok(Result.ok(orderView(order), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{id}/reship")
    @Transactional
    public ResponseEntity<?> reship(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, Object> request,
                                    @RequestHeader("Authorization") String authorization) {
        try {
            TransactionScope scope = authorize(authorization);
            Order original = requireScopedOrder(scope, id);
            if (!List.of("DELIVERED", "COMPLETED").contains(original.getStatus())) {
                throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order not eligible for reship");
            }
            Order reship = new Order();
            reship.setOrderNo("RSH" + java.util.UUID.randomUUID().toString().replace("-", "")
                .substring(0, 16).toUpperCase(Locale.ROOT));
            reship.setCustomerId(original.getCustomerId());
            reship.setTotalAmount(java.math.BigDecimal.ZERO);
            reship.setCurrency(original.getCurrency());
            reship.setChannel(original.getChannel());
            reship.setStatus("DRAFT");
            reship.setDraftOrder(true);
            reship.setPreviousOrderNumber(original.getOrderNo());
            reship.setSourceSystem("COMMERCE_RUNTIME");
            Order saved = orderRepository.save(reship);
            OrderOwnership ownership = new OrderOwnership();
            ownership.setOrderId(saved.getId());
            ownership.setOrderNo(saved.getOrderNo());
            ownership.setTenantId(scope.getTenantId());
            ownership.setMaisonId(scope.getMaisonId());
            ownership.setMarketId(scope.getMarketId());
            ownership.setSellingEntityId(scope.getSellingEntityId());
            orderOwnershipRepository.save(ownership);
            return ResponseEntity.ok(Result.ok(orderView(saved), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    private String resolveQuoteNo(String tenantId, String orderNo) {
        try {
            return orderQuoteLinkRepository.findByTenantIdAndOrderNo(tenantId, orderNo)
                .map(OrderQuoteLink::getQuoteNo).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Unable to resolve quote link for order {}: {}", orderNo, e.getMessage());
            return null;
        }
    }

    private void updateQuoteStatus(String tenantId, String orderNo, String status) {
        String quoteNo = resolveQuoteNo(tenantId, orderNo);
        if (quoteNo == null) return;
        quoteRepository.findByQuoteNo(quoteNo).ifPresent(quote -> {
            quote.setStatus(status);
            quoteRepository.save(quote);
        });
    }

    private Map<String, Object> orderView(Order order) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", order.getId());
        view.put("orderNo", order.getOrderNo());
        view.put("status", order.getStatus());
        view.put("channel", order.getChannel());
        view.put("storeCode", order.getStoreCode());
        view.put("boutiqueCode", order.getBoutiqueCode());
        view.put("customerId", order.getCustomerId());
        view.put("customerExternalId", order.getCustomerExternalId());
        view.put("totalAmount", order.getTotalAmount());
        view.put("currency", order.getCurrency());
        view.put("riskDecision", order.getRiskDecision());
        view.put("riskReviewer", order.getRiskReviewer());
        view.put("riskReviewAt", order.getRiskReviewAt());
        view.put("ecomManagerDecision", order.getEcomManagerDecision());
        view.put("ecomManagerComment", order.getEcomManagerComment());
        view.put("blockPicking", order.getBlockPicking());
        view.put("omsId", order.getOmsId());
        view.put("legacyNumber", order.getLegacyNumber());
        view.put("previousOrderNumber", order.getPreviousOrderNumber());
        view.put("returnNumber", order.getReturnNumber());
        view.put("sourceSystem", order.getSourceSystem());
        view.put("orderType", order.getOrderType());
        view.put("createdAt", order.getCreatedAt());
        view.put("updatedAt", order.getUpdatedAt());
        return view;
    }

    private void enqueue(String orderNo, String eventType, Map<String, Object> payload) {
        try {
            outboxWriter.enqueue("order", orderNo, eventType,
                objectMapper.writeValueAsString(payload), "order.events");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize " + eventType, e);
        }
    }

    private ResponseEntity<?> error(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE -> HttpStatus.CONFLICT;
            case DOWNSTREAM_ERROR, DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).body(Map.of(
            "code", e.getErrorCode().name(), "message", e.getMessage()));
    }

    private ResponseEntity<?> scopeError(IllegalStateException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.toLowerCase(java.util.Locale.ROOT).contains("scope")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("code", "TENANT_SCOPE_REQUIRED", "message", message));
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(Map.of("code", "INTERNAL_ERROR", "message", "Order command failed"));
    }
}
