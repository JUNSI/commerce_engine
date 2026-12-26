package com.deepcommerce.order.application.service;

import com.deepcommerce.order.adapter.amqp.OrderEventPublisher;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.entity.OrderStatusEnum;
import com.deepcommerce.order.domain.repository.OrderIdempotencyRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.service.OrderStateMachine;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import com.deepcommerce.order.infrastructure.grpc.RiskCheckClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class OrderService {
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderIdempotencyRepository idempotencyRepository;
    private final OrderStateMachine stateMachine;
    private final OrderEventPublisher eventPublisher;
    private final RiskCheckClient riskCheckClient;
    private final OrderSearchEventListener searchEventListener;

    /**
     * Create order with idempotency support (R2-503).
     * @param idempotencyKey unique key for deduplication; replay with same key returns same order
     * @param requestHash hash of request payload for parameter-mismatch detection
     */
    public Order createOrder(Long customerId, BigDecimal amount, String currency,
                              List<OrderItem> items, String channel, String idempotencyKey, String requestHash) {
        // Idempotency check
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = idempotencyRepository.findByBizKey(idempotencyKey);
            if (existing.isPresent()) {
                var record = existing.get();
                if (requestHash != null && !requestHash.equals(record.getRequestHash())) {
                    log.warn("Idempotency key {} reused with different params", idempotencyKey);
                    throw new DcException(DcErrorCode.CONFLICT,
                            "Idempotency-Key reused with different parameters");
                }
                log.info("Idempotent replay: returning existing order {} for key {}",
                        record.getOrderNo(), idempotencyKey);
                return orderRepository.findByOrderNo(record.getOrderNo())
                        .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND));
            }
        }

        Order order = new Order();
        order.setOrderNo(UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase());
        order.setCustomerId(customerId);
        order.setTotalAmount(amount);
        order.setCurrency(currency);
        order.setChannel(channel != null ? channel : "WEB");
        order.setStatus(OrderStatusEnum.DRAFT.name());
        order.setDraftOrder(true);
        Order saved = orderRepository.save(order);

        if (items != null) {
            for (OrderItem item : items) {
                item.setOrderId(saved.getId());
                orderItemRepository.save(item);
            }
        }

        // Record idempotency
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var record = new com.deepcommerce.order.domain.entity.OrderIdempotencyRecord();
            record.setBizKey(idempotencyKey);
            record.setOrderNo(saved.getOrderNo());
            record.setOrderId(saved.getId());
            record.setRequestHash(requestHash);
            idempotencyRepository.save(record);
        }

        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderCreated(saved.getOrderNo());
        return saved;
    }

    /** Create with channel and idempotency key (no request hash). */
    public Order createOrder(Long customerId, BigDecimal amount, String currency, List<OrderItem> items, String channel, String idempotencyKey) {
        return createOrder(customerId, amount, currency, items, channel, idempotencyKey, null);
    }

    /** Backward-compatible create without channel and idempotency key. */
    public Order createOrder(Long customerId, BigDecimal amount, String currency, List<OrderItem> items) {
        return createOrder(customerId, amount, currency, items, "WEB", null, null);
    }

    @Transactional(readOnly = true)
    public Order getOrder(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<Order> listOrders(Pageable pageable, String status) {
        if (status != null && !status.isEmpty()) {
            return orderRepository.findByStatus(status, pageable);
        }
        return orderRepository.findAll(pageable);
    }

    /** Only a deliberate business refusal may commit through the legacy exception contract. */
    private static final class RiskRefusal extends DcException {
        private RiskRefusal(DcErrorCode code) {
            super(code, code == DcErrorCode.DETECTION_RISK_REJECT
                    ? "Order rejected by risk check" : "Order requires risk review");
        }
    }

    @Transactional(rollbackFor = Exception.class, noRollbackFor = RiskRefusal.class)
    public Order confirmOrder(Long id) {
        Order order = getOrder(id);
        if ("CANCELLED".equals(order.getStatus()) && "REJECT".equals(order.getRiskDecision())) {
            throw new RiskRefusal(DcErrorCode.DETECTION_RISK_REJECT);
        }
        if (!"DRAFT".equals(order.getStatus())) throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION);
        if ("REVIEW".equals(order.getRiskDecision())) throw new RiskRefusal(DcErrorCode.DETECTION_RISK_REVIEW);
        var response = riskCheckClient.checkRisk(order.getOrderNo(), order.getCustomerId(), order.getChannel());
        if (response == null) throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, true);
        var decision = response.getDecision();
        if ("REJECT".equals(decision)) {
            order.setRiskDecision(decision);
            stateMachine.transition(order, OrderStatusEnum.CANCELLED);
            Order saved = orderRepository.save(order);
            eventPublisher.publishOrderCancelled(saved.getOrderNo(), "Risk rejected");
            searchEventListener.afterCommit(saved);
            throw new RiskRefusal(DcErrorCode.DETECTION_RISK_REJECT);
        }
        if ("REVIEW".equals(decision)) {
            order.setRiskDecision(decision);
            Order saved = orderRepository.save(order);
            eventPublisher.publishOrderRiskReview(saved.getOrderNo());
            searchEventListener.afterCommit(saved);
            throw new RiskRefusal(DcErrorCode.DETECTION_RISK_REVIEW);
        }
        if (!"PASS".equals(decision)) throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, true);
        order.setRiskDecision(decision);
        stateMachine.transition(order, OrderStatusEnum.CONFIRMED);
        order.setDraftOrder(false);
        Order saved = orderRepository.save(order);
        eventPublisher.publishOrderConfirmed(saved.getOrderNo());
        searchEventListener.afterCommit(saved);
        return saved;
    }

    public Order cancelOrder(Long id, String reason) {
        Order order = getOrder(id);
        if (OrderStatusEnum.valueOf(order.getStatus()).isTerminal()) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order is already terminal");
        }
        stateMachine.transition(order, OrderStatusEnum.CANCELLED);
        Order saved = orderRepository.save(order);
        eventPublisher.publishOrderCancelled(saved.getOrderNo(), reason);
        return saved;
    }

    public Order setRiskDecision(Long id, String decision, String reason) {
        Order order = getOrder(id);
        order.setRiskDecision(decision);
        order.setRiskReviewer("system");
        order.setRiskReviewAt(Instant.now());
        if ("REJECT".equalsIgnoreCase(decision) || "manualReject".equalsIgnoreCase(decision)) {
            stateMachine.transition(order, OrderStatusEnum.CANCELLED);
            eventPublisher.publishOrderCancelled(order.getOrderNo(), reason != null ? reason : "Risk rejected");
        } else if ("PASS".equalsIgnoreCase(decision) || "manualAccept".equalsIgnoreCase(decision)) {
            eventPublisher.publishOrderRiskReleased(order.getOrderNo());
        } else if ("manualReview".equalsIgnoreCase(decision)) {
            stateMachine.transition(order, OrderStatusEnum.RISK_REVIEW);
            eventPublisher.publishOrderRiskReview(order.getOrderNo());
        }
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        return saved;
    }

    public Order ecomDecision(Long id, String decision, String comment) {
        Order order = getOrder(id);
        if (!"Pending".equalsIgnoreCase(order.getEcomManagerDecision()) &&
            order.getEcomManagerDecision() != null) {
            throw new DcException(DcErrorCode.CONFLICT, "ECOM decision already made");
        }
        order.setEcomManagerDecision(decision);
        order.setEcomManagerComment(comment);
        order.setEcomManagerValidationDate(Instant.now());
        if ("Rejected".equalsIgnoreCase(decision)) {
            stateMachine.transition(order, OrderStatusEnum.CANCELLED);
            eventPublisher.publishOrderCancelled(order.getOrderNo(), "ECOM rejected: " + comment);
        }
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        return saved;
    }

    public Order applyActions(Long id, List<Map<String, Object>> actions) {
        Order order = getOrder(id);
        for (Map<String, Object> action : actions) {
            String actionType = (String) action.get("action");
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = (Map<String, Object>) action.getOrDefault("payload", Map.of());
            switch (actionType) {
                case "setComment" -> log.info("Comment on order {}: {}", id, payload.get("comment"));
                case "blockPicking" -> order.setBlockPicking(true);
                case "unblockPicking" -> order.setBlockPicking(false);
                case "setCustomField" -> log.info("Custom field on order {}: {}={}", id, payload.get("key"), payload.get("value"));
                default -> log.warn("Unknown order action: {}", actionType);
            }
        }
        return orderRepository.save(order);
    }

    public Order holdOrder(Long id, String reason) {
        Order order = getOrder(id);
        order.setBlockPicking(true);
        log.info("Order {} held: {}", id, reason);
        return orderRepository.save(order);
    }

    public Order releaseHold(Long id) {
        Order order = getOrder(id);
        order.setBlockPicking(false);
        log.info("Order {} hold released", id);
        return orderRepository.save(order);
    }

    public Order createReturn(Long orderId, List<Map<String, Object>> items) {
        Order order = getOrder(orderId);
        stateMachine.transition(order, OrderStatusEnum.RETURNING);
        order.setReturnNumber("RET" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        return orderRepository.save(order);
    }

    public Order auditReturn(Long returnOrderId, String decision) {
        Order order = getOrder(returnOrderId);
        if (!"RETURNING".equals(order.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Order is not in RETURNING status");
        }
        if ("approved".equalsIgnoreCase(decision)) {
            stateMachine.transition(order, OrderStatusEnum.RETURNED);
        } else {
            stateMachine.transition(order, OrderStatusEnum.COMPLETED);
        }
        return orderRepository.save(order);
    }

    public Order resetReturn(Long returnOrderId) {
        Order order = getOrder(returnOrderId);
        order.setReturnNumber(null);
        stateMachine.transition(order, OrderStatusEnum.COMPLETED);
        return orderRepository.save(order);
    }

    public Map<String, Object> checkReplacementEligible(Long id) {
        Order order = getOrder(id);
        boolean eligible = "DELIVERED".equals(order.getStatus()) || "COMPLETED".equals(order.getStatus());
        return Map.of("orderId", order.getOrderNo(), "eligible", eligible,
                "reason", eligible ? "OK" : "Order not delivered yet");
    }

    public Order createReplacement(Long id, List<Map<String, Object>> items) {
        Order original = getOrder(id);
        Order replacement = new Order();
        replacement.setOrderNo(UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase());
        replacement.setCustomerId(original.getCustomerId());
        replacement.setTotalAmount(BigDecimal.ZERO);
        replacement.setCurrency(original.getCurrency());
        replacement.setStatus(OrderStatusEnum.DRAFT.name());
        replacement.setChannel(original.getChannel());
        replacement.setPreviousOrderNumber(original.getOrderNo());
        replacement.setDraftOrder(true);
        return orderRepository.save(replacement);
    }

    public Order onPaymentCompleted(Long id) {
        Order order = getOrder(id);
        stateMachine.transition(order, OrderStatusEnum.PAID);
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderPaid(saved.getOrderNo());
        return saved;
    }

    public Order onOmsAllocated(Long id) {
        Order order = getOrder(id);
        stateMachine.transition(order, OrderStatusEnum.ALLOCATED);
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderAllocated(saved.getOrderNo());
        return saved;
    }

    public Order onLogisticsShipped(Long id, String trackingNo) {
        Order order = getOrder(id);
        stateMachine.transition(order, OrderStatusEnum.SHIPPED);
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderShipped(saved.getOrderNo(), trackingNo);
        return saved;
    }

    public Order onLogisticsDelivered(Long id) {
        Order order = getOrder(id);
        stateMachine.transition(order, OrderStatusEnum.DELIVERED);
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderDelivered(saved.getOrderNo());
        return saved;
    }

    public Order onOrderCompleted(Long id) {
        Order order = getOrder(id);
        stateMachine.transition(order, OrderStatusEnum.COMPLETED);
        Order saved = orderRepository.save(order);
        searchEventListener.syncToElasticsearch(saved);
        eventPublisher.publishOrderCompleted(saved.getOrderNo());
        return saved;
    }

    /** R2-504: Staged Edit — apply incremental edits to a draft order. */
    public Order stagedEdit(Long id, List<Map<String, Object>> edits) {
        Order order = getOrder(id);
        if (!Boolean.TRUE.equals(order.getDraftOrder())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Only draft orders can be staged edited");
        }
        for (Map<String, Object> edit : edits) {
            String type = (String) edit.get("type");
            switch (type) {
                case "setDeliveryDate" -> order.setRequestedDeliveryDate(java.time.LocalDate.parse((String) edit.get("value")));
                case "setComment" -> log.info("Staged edit comment on order {}: {}", id, edit.get("value"));
                default -> log.warn("Unknown staged edit type: {}", type);
            }
        }
        order.setDraftStep("edited");
        return orderRepository.save(order);
    }

    /** R2-507: Reship — create a reshipment order for delivered/completed orders. */
    public Order createReship(Long originalOrderId, List<Map<String, Object>> items, String reason) {
        Order original = getOrder(originalOrderId);
        if (!"DELIVERED".equals(original.getStatus()) && !"COMPLETED".equals(original.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION, "Reship only allowed for delivered/completed orders");
        }
        Order reship = new Order();
        reship.setOrderNo("RSH" + UUID.randomUUID().toString().replace("-", "").substring(0, 13).toUpperCase());
        reship.setCustomerId(original.getCustomerId());
        reship.setTotalAmount(BigDecimal.ZERO);
        reship.setCurrency(original.getCurrency());
        reship.setStatus(OrderStatusEnum.DRAFT.name());
        reship.setChannel(original.getChannel());
        reship.setPreviousOrderNumber(original.getOrderNo());
        reship.setDraftOrder(true);
        reship.setSourceSystem("reship");
        Order saved = orderRepository.save(reship);
        log.info("Created reship order {} for original {}, reason: {}", saved.getOrderNo(), original.getOrderNo(), reason);
        eventPublisher.publishOrderReshipCreated(saved.getOrderNo(), original.getOrderNo(), reason);
        return saved;
    }
}
