package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SagaService {

    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final OrderRepository orderRepository;
    private final DataPermissionService permissions;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final StockRepository stockRepository;
    private final ReservationRepository reservationRepository;
    private final DetectionService detectionService;
    private final ComplianceService complianceService;
    private final OrderStateMachine orderStateMachine;
    private final SagaDefinitionRepository sagaDefinitionRepository;

    // Saga definitions
    private static final List<SagaStepDef> ORDER_CHECKOUT_STEPS = List.of(
            new SagaStepDef("RESERVE_INVENTORY", "Reserve inventory", "ACTION"),
            new SagaStepDef("RISK_DETECTION", "Risk detection", "ACTION"),
            new SagaStepDef("CREATE_PAYMENT", "Create payment", "ACTION"),
            new SagaStepDef("INITIATE_PAYMENT", "Initiate payment", "ACTION"),
            new SagaStepDef("WAIT_CALLBACK", "Wait for payment callback", "ACTION")
    );

    private static final List<SagaStepDef> ORDER_CANCEL_STEPS = List.of(
            new SagaStepDef("CANCEL_PAYMENT", "Cancel or refund payment", "ACTION"),
            new SagaStepDef("RELEASE_INVENTORY", "Release reserved inventory", "ACTION"),
            new SagaStepDef("CANCEL_ORDER", "Cancel order", "ACTION")
    );

    private static final List<SagaStepDef> ORDER_RETURN_STEPS = List.of(
            new SagaStepDef("VALIDATE_RETURN", "Validate return eligibility", "ACTION"),
            new SagaStepDef("RELEASE_INVENTORY", "Release inventory for returned items", "ACTION"),
            new SagaStepDef("REFUND_PAYMENT", "Refund payment", "ACTION"),
            new SagaStepDef("CLOSE_ORDER", "Close order with return mark", "ACTION")
    );

    private static final List<SagaStepDef> ORDER_EXCHANGE_STEPS = List.of(
            new SagaStepDef("VALIDATE_EXCHANGE", "Validate exchange eligibility", "ACTION"),
            new SagaStepDef("RELEASE_OLD_INVENTORY", "Release old item inventory", "ACTION"),
            new SagaStepDef("RESERVE_NEW_INVENTORY", "Reserve new item inventory", "ACTION"),
            new SagaStepDef("CREATE_REPLACEMENT_ORDER", "Create replacement order", "ACTION")
    );

    public record SagaStepDef(String name, String description, String type) {}

    private boolean visible(OrderEntity order) {
        return order.getOrderNo() != null && !order.getOrderNo().isBlank()
                && permissions.canAccessChannel(order.getChannel());
    }

    private OrderEntity visibleOrder(Long id) {
        return orderRepository.findById(id).filter(this::visible)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    private OrderEntity visibleOrder(String number) {
        return orderRepository.findByOrderNo(number).filter(this::visible)
                .filter(order -> order.getOrderNo().equals(number))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @Transactional(readOnly = true)
    public List<SagaInstance> visibleSagas(String status, String number) {
        var caller = UserContext.get();
        if (caller == null || caller.getChannelScope() == null || caller.getChannelScope().isEmpty()) {
            return List.of();
        }
        // Database collations can equate distinct identifiers. Recheck exact values before paging.
        return sagaInstanceRepository.findLinked(caller.getChannelScope(), status, number).stream()
                .filter(row -> permissions.canAccessChannel(row.getChannel()))
                .filter(row -> !row.getLinkedNumber().isBlank()
                        && row.getLinkedNumber().equals(row.getInstance().getOrderNo()))
                .filter(row -> number == null || number.equals(row.getLinkedNumber()))
                .map(SagaInstanceRepository.LinkedSaga::getInstance).toList();
    }

    @Transactional(readOnly = true)
    public SagaInstance visibleSaga(Long id) {
        return sagaInstanceRepository.findById(id)
                .filter(saga -> orderRepository.findByOrderNo(saga.getOrderNo()).filter(this::visible)
                        .filter(order -> order.getOrderNo().equals(saga.getOrderNo())).isPresent())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saga not found"));
    }

    @Transactional
    public SagaInstance startOrderSaga(Long orderId) {
        OrderEntity order = visibleOrder(orderId);

        // Check if saga already running
        sagaInstanceRepository.findByOrderNoAndStatusIn(order.getOrderNo(),
                        List.of("PENDING", "RUNNING", "COMPENSATING"))
                .ifPresent(s -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Saga already running for order");
                });

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("ORDER_CHECKOUT");
        saga.setSagaName("Order Checkout Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus("RUNNING");
        saga.setCurrentStep("RESERVE_INVENTORY");
        saga.setCurrentStepIndex(0);
        saga.setStartedAt(LocalDateTime.now());
        SagaInstance saved = sagaInstanceRepository.save(saga);

        // Execute step 1: Reserve inventory
        executeReserveInventory(saved, order);

        return sagaInstanceRepository.findById(saved.getId()).orElse(saved);
    }

    @Transactional
    public void executeReserveInventory(SagaInstance saga, OrderEntity order) {
        logStepStart(saga, 0, "RESERVE_INVENTORY", "ACTION");

        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        if (items.isEmpty()) {
            logStepFail(saga, 0, "No items to reserve");
            triggerCompensation(saga, order);
            return;
        }

        boolean allReserved = true;
        for (OrderItem item : items) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(item.getSku()))
                    .findFirst()
                    .orElse(null);
            if (stock == null || stock.getAvailableQty() < item.getQuantity()) {
                allReserved = false;
                logStepFail(saga, 0, "Insufficient stock for SKU: " + item.getSku());
                break;
            }
        }

        if (!allReserved) {
            triggerCompensation(saga, order);
            return;
        }

        // Reserve all items
        for (OrderItem item : items) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(item.getSku()))
                    .findFirst()
                    .orElseThrow();
            stock.setAvailableQty(stock.getAvailableQty() - item.getQuantity());
            stock.setReservedQty(stock.getReservedQty() + item.getQuantity());
            stockRepository.save(stock);

            Reservation r = new Reservation();
            r.setReservationNo("RES" + System.currentTimeMillis() + "_" + item.getSku());
            r.setOrderNo(order.getOrderNo());
            r.setSku(item.getSku());
            r.setQuantity(item.getQuantity());
            r.setStatus("RESERVED");
            r.setWarehouseCode(stock.getWarehouseCode());
            reservationRepository.save(r);
        }

        logStepSuccess(saga, 0, "Inventory reserved");
        advanceSaga(saga, order, 1);
    }

    @Transactional
    public void executeRiskDetection(SagaInstance saga, OrderEntity order) {
        logStepStart(saga, 1, "RISK_DETECTION", "ACTION");

        DetectionService.DetectionResult detection = detectionService.evaluate(order);
        ComplianceService.ComplianceResult compliance = complianceService.check(order);

        if (detection.decision() == DetectionService.Decision.REJECT) {
            order.setRiskDecision("REJECTED");
            order.setRiskReason(detection.reason());
            orderRepository.save(order);
            logStepFail(saga, 1, "Detection rejected: " + detection.reason());
            triggerCompensation(saga, order);
            return;
        }

        if (compliance.decision() == ComplianceService.Decision.BLOCK) {
            order.setRiskDecision("BLOCKED");
            order.setRiskReason("Compliance: " + compliance.triggeredRule());
            orderRepository.save(order);
            logStepFail(saga, 1, "Compliance blocked: " + compliance.triggeredRule());
            triggerCompensation(saga, order);
            return;
        }

        if (detection.decision() == DetectionService.Decision.REVIEW) {
            order.setRiskDecision("REVIEW");
            order.setRiskReason(detection.reason());
            order.setStatus("RISK_REVIEW");
            orderRepository.save(order);
            recordOrderStatusChange(order.getId(), saga.getSagaType(), "RISK_REVIEW", "Saga", detection.reason());
            logStepSuccess(saga, 1, "Detection triggered REVIEW");
            pauseSagaForReview(saga, order);
            return;
        }

        logStepSuccess(saga, 1, "Risk passed");
        advanceSaga(saga, order, 2);
    }

    @Transactional
    public void executeCreatePayment(SagaInstance saga, OrderEntity order) {
        logStepStart(saga, 2, "CREATE_PAYMENT", "ACTION");

        Payment p = new Payment();
        p.setPaymentNo("PAY" + System.currentTimeMillis());
        p.setOrderNo(order.getOrderNo());
        p.setAmount(order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO);
        p.setCurrency(order.getCurrency());
        p.setStatus("CREATED");
        p.setPaymentMethod("ALIPAY");
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX001");
        tx.setType("CREATE");
        tx.setStatus("SUCCESS");
        tx.setAmount(saved.getAmount());
        tx.setCurrency(saved.getCurrency());
        tx.setGatewayResponse("Payment created in saga");
        paymentTransactionRepository.save(tx);

        logStepSuccess(saga, 2, "Payment created: " + saved.getPaymentNo());
        advanceSaga(saga, order, 3);
    }

    @Transactional
    public void executeInitiatePayment(SagaInstance saga, OrderEntity order) {
        logStepStart(saga, 3, "INITIATE_PAYMENT", "ACTION");

        Payment p = paymentRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(py -> py.getOrderNo().equals(order.getOrderNo()) && "CREATED".equals(py.getStatus()))
                .findFirst()
                .orElse(null);

        if (p == null) {
            logStepFail(saga, 3, "Payment not found");
            triggerCompensation(saga, order);
            return;
        }

        p.setStatus("PAYING");
        paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(p.getId());
        tx.setTxNo(p.getPaymentNo() + "-TX002");
        tx.setType("INITIATE");
        tx.setStatus("SUCCESS");
        tx.setAmount(p.getAmount());
        tx.setCurrency(p.getCurrency());
        tx.setGatewayResponse("Gateway redirect issued");
        paymentTransactionRepository.save(tx);

        logStepSuccess(saga, 3, "Payment initiated");
        advanceSaga(saga, order, 4);
    }

    @Transactional
    public void pauseSagaForReview(SagaInstance saga, OrderEntity order) {
        saga.setStatus("PAUSED_REVIEW");
        saga.setCurrentStep("RISK_DETECTION");
        saga.setCurrentStepIndex(1);
        sagaInstanceRepository.save(saga);
        log.info("Saga {} paused for risk review on order {}", saga.getId(), order.getOrderNo());
    }

    @Transactional
    public SagaInstance resumeSagaAfterReview(Long sagaId, boolean approved, String reviewer) {
        SagaInstance saga = sagaInstanceRepository.findById(sagaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saga not found"));

        OrderEntity order = visibleOrder(saga.getOrderNo());
        if (!"PAUSED_REVIEW".equals(saga.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Saga is not in review pause state");
        }

        if (approved) {
            order.setRiskDecision("REVIEW_APPROVED");
            order.setRiskReason("Approved by " + reviewer);
            orderRepository.save(order);
            log.info("Saga {} resumed after review approval by {}", saga.getId(), reviewer);
            logStepSuccess(saga, 1, "Risk review approved by " + reviewer);
            advanceSaga(saga, order, 2);
        } else {
            order.setRiskDecision("REVIEW_REJECTED");
            order.setRiskReason("Rejected by " + reviewer);
            orderRepository.save(order);
            logStepFail(saga, 1, "Risk review rejected by " + reviewer);
            triggerCompensation(saga, order);
        }

        return sagaInstanceRepository.findById(sagaId).orElse(saga);
    }

    @Transactional
    public void advanceSaga(SagaInstance saga, OrderEntity order, int nextStepIndex) {
        if (nextStepIndex >= ORDER_CHECKOUT_STEPS.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            log.info("Saga {} completed for order {}", saga.getId(), order.getOrderNo());
            return;
        }

        SagaStepDef nextStep = ORDER_CHECKOUT_STEPS.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        // Execute next step synchronously
        switch (nextStep.name()) {
            case "RISK_DETECTION" -> executeRiskDetection(saga, order);
            case "CREATE_PAYMENT" -> executeCreatePayment(saga, order);
            case "INITIATE_PAYMENT" -> executeInitiatePayment(saga, order);
            case "WAIT_CALLBACK" -> {
                logStepStart(saga, nextStepIndex, "WAIT_CALLBACK", "ACTION");
                logStepSuccess(saga, nextStepIndex, "Waiting for external callback");
                saga.setStatus("WAITING_CALLBACK");
                sagaInstanceRepository.save(saga);
            }
        }
    }

    @Transactional
    public void triggerCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        // Compensate payment
        List<Payment> payments = paymentRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(p -> p.getOrderNo().equals(order.getOrderNo()))
                .toList();
        for (Payment p : payments) {
            if (!"CANCELLED".equals(p.getStatus()) && !"REFUNDED".equals(p.getStatus())) {
                p.setStatus("CANCELLED");
                paymentRepository.save(p);

                PaymentTransaction tx = new PaymentTransaction();
                tx.setPaymentId(p.getId());
                tx.setTxNo(p.getPaymentNo() + "-TX-COMP");
                tx.setType("COMPENSATION");
                tx.setStatus("SUCCESS");
                tx.setAmount(BigDecimal.ZERO);
                tx.setCurrency(p.getCurrency());
                tx.setGatewayResponse("Payment cancelled by saga compensation");
                paymentTransactionRepository.save(tx);

                logCompensationStep(saga, "CANCEL_PAYMENT", "Payment " + p.getPaymentNo() + " cancelled");
            }
        }

        // Compensate inventory
        List<Reservation> reservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "RESERVED".equals(r.getStatus()))
                .toList();
        for (Reservation r : reservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
                stock.setReservedQty(stock.getReservedQty() - r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("RELEASED");
            reservationRepository.save(r);
            logCompensationStep(saga, "RELEASE_INVENTORY", "Reservation " + r.getReservationNo() + " released");
        }

        // Cancel order
        if (!"CANCELLED".equals(order.getStatus())) {
            String fromStatus = order.getStatus();
            order.setStatus("CANCELLED");
            order.setCancelReason("Saga compensation");
            orderRepository.save(order);
            recordOrderStatusChange(order.getId(), fromStatus, "CANCELLED", "Saga", "Saga compensation");
        }

        saga.setStatus("COMPENSATED");
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
        log.info("Saga {} compensation completed for order {}", saga.getId(), order.getOrderNo());
    }

    @Transactional
    public SagaInstance handlePaymentCallback(String orderNo, boolean success) {
        OrderEntity order = visibleOrder(orderNo);
        SagaInstance saga = sagaInstanceRepository.findByOrderNoAndStatusIn(orderNo,
                        List.of("WAITING_CALLBACK", "RUNNING", "PAUSED_REVIEW"))
                .filter(candidate -> orderNo.equals(candidate.getOrderNo()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No active saga for order"));

        Payment p = paymentRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(py -> py.getOrderNo().equals(orderNo) && "PAYING".equals(py.getStatus()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));

        if (success) {
            p.setStatus("SUCCESS");
            p.setPaidAt(LocalDateTime.now());
            paymentRepository.save(p);

            PaymentTransaction tx = new PaymentTransaction();
            tx.setPaymentId(p.getId());
            tx.setTxNo(p.getPaymentNo() + "-TX003");
            tx.setType("CALLBACK");
            tx.setStatus("SUCCESS");
            tx.setAmount(p.getAmount());
            tx.setCurrency(p.getCurrency());
            tx.setGatewayResponse("Payment callback success");
            paymentTransactionRepository.save(tx);

            logStepSuccess(saga, 4, "Payment callback success");

            // Update order to PAID
            if (orderStateMachine.canTransition(order.getStatus(), "PAID")) {
                String fromStatus = order.getStatus();
                order.setStatus("PAID");
                orderRepository.save(order);
                recordOrderStatusChange(order.getId(), fromStatus, "PAID", "Saga", "Payment callback success");
            }

            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(5);
            saga.setCompletedAt(LocalDateTime.now());
        } else {
            p.setStatus("FAILED");
            paymentRepository.save(p);

            PaymentTransaction tx = new PaymentTransaction();
            tx.setPaymentId(p.getId());
            tx.setTxNo(p.getPaymentNo() + "-TX003");
            tx.setType("CALLBACK");
            tx.setStatus("FAILED");
            tx.setAmount(p.getAmount());
            tx.setCurrency(p.getCurrency());
            tx.setGatewayResponse("Payment callback failed");
            paymentTransactionRepository.save(tx);

            logStepFail(saga, 4, "Payment callback failed");
            triggerCompensation(saga, order);
        }

        return sagaInstanceRepository.save(saga);
    }

    // Helper methods
    private void logStepStart(SagaInstance saga, int seq, String stepName, String stepType) {
        SagaStepLog log = new SagaStepLog();
        log.setSagaInstanceId(saga.getId());
        log.setStepName(stepName);
        log.setStepType(stepType);
        log.setStatus("PENDING");
        log.setSequence(seq);
        log.setStartedAt(LocalDateTime.now());
        sagaStepLogRepository.save(log);
    }

    private void logStepSuccess(SagaInstance saga, int seq, String output) {
        List<SagaStepLog> logs = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId());
        for (SagaStepLog sl : logs) {
            if (sl.getSequence() == seq && "PENDING".equals(sl.getStatus())) {
                sl.setStatus("SUCCESS");
                sl.setOutputData(output);
                sl.setCompletedAt(LocalDateTime.now());
                sagaStepLogRepository.save(sl);
                break;
            }
        }
    }

    private void logStepFail(SagaInstance saga, int seq, String error) {
        List<SagaStepLog> logs = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId());
        for (SagaStepLog sl : logs) {
            if (sl.getSequence() == seq && "PENDING".equals(sl.getStatus())) {
                sl.setStatus("FAILED");
                sl.setErrorMessage(error);
                sl.setCompletedAt(LocalDateTime.now());
                sagaStepLogRepository.save(sl);
                break;
            }
        }
    }

    private void logCompensationStep(SagaInstance saga, String stepName, String output) {
        int seq = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId()).size();
        SagaStepLog log = new SagaStepLog();
        log.setSagaInstanceId(saga.getId());
        log.setStepName(stepName);
        log.setStepType("COMPENSATION");
        log.setStatus("SUCCESS");
        log.setSequence(seq);
        log.setOutputData(output);
        log.setStartedAt(LocalDateTime.now());
        log.setCompletedAt(LocalDateTime.now());
        sagaStepLogRepository.save(log);
    }

    private void recordOrderStatusChange(Long orderId, String fromStatus, String toStatus, String changedBy, String reason) {
        OrderStatusHistory h = new OrderStatusHistory();
        h.setOrderId(orderId);
        h.setFromStatus(fromStatus);
        h.setToStatus(toStatus);
        h.setChangedBy(changedBy);
        h.setReason(reason);
        orderStatusHistoryRepository.save(h);
    }

    // ========== Cancel Order Saga ==========
    @Transactional
    public SagaInstance startCancelSaga(Long orderId, String reason) {
        OrderEntity order = visibleOrder(orderId);

        if (!orderStateMachine.canTransition(order.getStatus(), "CANCELLED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order cannot be cancelled from status: " + order.getStatus());
        }

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("ORDER_CANCEL");
        saga.setSagaName("Order Cancel Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus("RUNNING");
        saga.setCurrentStep("CANCEL_PAYMENT");
        saga.setCurrentStepIndex(0);
        saga.setStartedAt(LocalDateTime.now());
        SagaInstance saved = sagaInstanceRepository.save(saga);

        executeCancelPayment(saved, order, reason);
        return sagaInstanceRepository.findById(saved.getId()).orElse(saved);
    }

    @Transactional
    public void executeCancelPayment(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 0, "CANCEL_PAYMENT", "ACTION");
        List<Payment> payments = paymentRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(p -> p.getOrderNo().equals(order.getOrderNo()))
                .toList();

        for (Payment p : payments) {
            if ("SUCCESS".equals(p.getStatus()) || "PAID".equals(p.getStatus())) {
                p.setStatus("REFUNDING");
                paymentRepository.save(p);

                PaymentTransaction tx = new PaymentTransaction();
                tx.setPaymentId(p.getId());
                tx.setTxNo(p.getPaymentNo() + "-REFUND");
                tx.setType("REFUND");
                tx.setStatus("PENDING");
                tx.setAmount(p.getAmount());
                tx.setCurrency(p.getCurrency());
                tx.setGatewayResponse("Refund initiated in cancel saga");
                paymentTransactionRepository.save(tx);

                logCompensationStep(saga, "REFUND_PAYMENT", "Payment " + p.getPaymentNo() + " refund initiated");
            } else if (!"CANCELLED".equals(p.getStatus()) && !"REFUNDED".equals(p.getStatus())) {
                p.setStatus("CANCELLED");
                paymentRepository.save(p);

                PaymentTransaction tx = new PaymentTransaction();
                tx.setPaymentId(p.getId());
                tx.setTxNo(p.getPaymentNo() + "-CANCEL");
                tx.setType("CANCEL");
                tx.setStatus("SUCCESS");
                tx.setAmount(BigDecimal.ZERO);
                tx.setCurrency(p.getCurrency());
                tx.setGatewayResponse("Payment cancelled in cancel saga");
                paymentTransactionRepository.save(tx);
            }
        }

        logStepSuccess(saga, 0, "Payment cancel/refund processed");
        advanceCancelSaga(saga, order, reason, 1);
    }

    @Transactional
    public void executeReleaseInventoryForCancel(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 1, "RELEASE_INVENTORY", "ACTION");
        List<Reservation> reservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "RESERVED".equals(r.getStatus()))
                .toList();

        for (Reservation r : reservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
                stock.setReservedQty(stock.getReservedQty() - r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("RELEASED");
            reservationRepository.save(r);
            logCompensationStep(saga, "RELEASE_INVENTORY", "Reservation " + r.getReservationNo() + " released");
        }

        logStepSuccess(saga, 1, "Inventory released");
        advanceCancelSaga(saga, order, reason, 2);
    }

    @Transactional
    public void executeCancelOrder(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 2, "CANCEL_ORDER", "ACTION");
        String fromStatus = order.getStatus();
        order.setStatus("CANCELLED");
        order.setCancelReason(reason != null ? reason : "Saga cancel");
        orderRepository.save(order);
        recordOrderStatusChange(order.getId(), fromStatus, "CANCELLED", "Saga", reason);

        logStepSuccess(saga, 2, "Order cancelled");
        saga.setStatus("COMPLETED");
        saga.setCurrentStep(null);
        saga.setCurrentStepIndex(3);
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
        log.info("Cancel saga {} completed for order {}", saga.getId(), order.getOrderNo());
    }

    @Transactional
    public void advanceCancelSaga(SagaInstance saga, OrderEntity order, String reason, int nextStepIndex) {
        if (nextStepIndex >= ORDER_CANCEL_STEPS.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = ORDER_CANCEL_STEPS.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_INVENTORY" -> executeReleaseInventoryForCancel(saga, order, reason);
            case "CANCEL_ORDER" -> executeCancelOrder(saga, order, reason);
        }
    }

    // ========== Return Order Saga ==========
    @Transactional
    public SagaInstance startReturnSaga(Long orderId, String reason) {
        OrderEntity order = visibleOrder(orderId);

        if (!"DELIVERED".equals(order.getStatus()) && !"SHIPPED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order must be DELIVERED or SHIPPED to initiate return, current: " + order.getStatus());
        }

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("ORDER_RETURN");
        saga.setSagaName("Order Return Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus("RUNNING");
        saga.setCurrentStep("VALIDATE_RETURN");
        saga.setCurrentStepIndex(0);
        saga.setStartedAt(LocalDateTime.now());
        SagaInstance saved = sagaInstanceRepository.save(saga);

        executeValidateReturn(saved, order, reason);
        return sagaInstanceRepository.findById(saved.getId()).orElse(saved);
    }

    @Transactional
    public void executeValidateReturn(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 0, "VALIDATE_RETURN", "ACTION");
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        if (items.isEmpty()) {
            logStepFail(saga, 0, "No items found for return");
            triggerReturnCompensation(saga, order);
            return;
        }

        logStepSuccess(saga, 0, "Return validated for " + items.size() + " items");
        advanceReturnSaga(saga, order, reason, 1);
    }

    @Transactional
    public void executeReleaseInventoryForReturn(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 1, "RELEASE_INVENTORY", "ACTION");
        List<Reservation> reservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "CONFIRMED".equals(r.getStatus()))
                .toList();

        for (Reservation r : reservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("RETURNED");
            reservationRepository.save(r);
        }

        logStepSuccess(saga, 1, "Inventory released for return");
        advanceReturnSaga(saga, order, reason, 2);
    }

    @Transactional
    public void executeRefundPayment(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 2, "REFUND_PAYMENT", "ACTION");
        List<Payment> payments = paymentRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(p -> p.getOrderNo().equals(order.getOrderNo()) && "SUCCESS".equals(p.getStatus()))
                .toList();

        for (Payment p : payments) {
            p.setStatus("REFUNDING");
            paymentRepository.save(p);

            PaymentTransaction tx = new PaymentTransaction();
            tx.setPaymentId(p.getId());
            tx.setTxNo(p.getPaymentNo() + "-REFUND");
            tx.setType("REFUND");
            tx.setStatus("PENDING");
            tx.setAmount(p.getAmount());
            tx.setCurrency(p.getCurrency());
            tx.setGatewayResponse("Refund initiated in return saga");
            paymentTransactionRepository.save(tx);
        }

        logStepSuccess(saga, 2, "Refund initiated");
        advanceReturnSaga(saga, order, reason, 3);
    }

    @Transactional
    public void executeCloseOrderForReturn(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 3, "CLOSE_ORDER", "ACTION");
        String fromStatus = order.getStatus();
        order.setStatus("RETURNED");
        order.setCancelReason(reason != null ? reason : "Saga return");
        orderRepository.save(order);
        recordOrderStatusChange(order.getId(), fromStatus, "RETURNED", "Saga", reason);

        logStepSuccess(saga, 3, "Order closed as returned");
        saga.setStatus("COMPLETED");
        saga.setCurrentStep(null);
        saga.setCurrentStepIndex(4);
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
    }

    @Transactional
    public void advanceReturnSaga(SagaInstance saga, OrderEntity order, String reason, int nextStepIndex) {
        if (nextStepIndex >= ORDER_RETURN_STEPS.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = ORDER_RETURN_STEPS.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_INVENTORY" -> executeReleaseInventoryForReturn(saga, order, reason);
            case "REFUND_PAYMENT" -> executeRefundPayment(saga, order, reason);
            case "CLOSE_ORDER" -> executeCloseOrderForReturn(saga, order, reason);
        }
    }

    @Transactional
    public void triggerReturnCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Return saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        List<Reservation> reservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "RETURNED".equals(r.getStatus()))
                .toList();
        for (Reservation r : reservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() - r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("CONFIRMED");
            reservationRepository.save(r);
            logCompensationStep(saga, "RE_RESERVE_INVENTORY", "Reservation " + r.getReservationNo() + " re-reserved");
        }

        saga.setStatus("COMPENSATED");
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
    }

    // ========== Exchange Order Saga ==========
    @Transactional
    public SagaInstance startExchangeSaga(Long orderId, String reason) {
        OrderEntity order = visibleOrder(orderId);

        if (!"DELIVERED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order must be DELIVERED to initiate exchange, current: " + order.getStatus());
        }

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("ORDER_EXCHANGE");
        saga.setSagaName("Order Exchange Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus("RUNNING");
        saga.setCurrentStep("VALIDATE_EXCHANGE");
        saga.setCurrentStepIndex(0);
        saga.setStartedAt(LocalDateTime.now());
        SagaInstance saved = sagaInstanceRepository.save(saga);

        executeValidateExchange(saved, order, reason);
        return sagaInstanceRepository.findById(saved.getId()).orElse(saved);
    }

    @Transactional
    public void executeValidateExchange(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 0, "VALIDATE_EXCHANGE", "ACTION");
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        if (items.isEmpty()) {
            logStepFail(saga, 0, "No items found for exchange");
            triggerExchangeCompensation(saga, order);
            return;
        }

        logStepSuccess(saga, 0, "Exchange validated for " + items.size() + " items");
        advanceExchangeSaga(saga, order, reason, 1);
    }

    @Transactional
    public void executeReleaseOldInventory(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 1, "RELEASE_OLD_INVENTORY", "ACTION");
        List<Reservation> reservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "CONFIRMED".equals(r.getStatus()))
                .toList();

        for (Reservation r : reservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("EXCHANGED");
            reservationRepository.save(r);
        }

        logStepSuccess(saga, 1, "Old inventory released");
        advanceExchangeSaga(saga, order, reason, 2);
    }

    @Transactional
    public void executeReserveNewInventory(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 2, "RESERVE_NEW_INVENTORY", "ACTION");
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        boolean allReserved = true;
        for (OrderItem item : items) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(item.getSku()))
                    .findFirst()
                    .orElse(null);
            if (stock == null || stock.getAvailableQty() < item.getQuantity()) {
                allReserved = false;
                logStepFail(saga, 2, "Insufficient stock for SKU: " + item.getSku());
                break;
            }
        }

        if (!allReserved) {
            triggerExchangeCompensation(saga, order);
            return;
        }

        for (OrderItem item : items) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(item.getSku()))
                    .findFirst()
                    .orElseThrow();
            stock.setAvailableQty(stock.getAvailableQty() - item.getQuantity());
            stock.setReservedQty(stock.getReservedQty() + item.getQuantity());
            stockRepository.save(stock);

            Reservation r = new Reservation();
            r.setReservationNo("EX" + System.currentTimeMillis() + "_" + item.getSku());
            r.setOrderNo(order.getOrderNo());
            r.setSku(item.getSku());
            r.setQuantity(item.getQuantity());
            r.setStatus("RESERVED");
            r.setWarehouseCode(stock.getWarehouseCode());
            reservationRepository.save(r);
        }

        logStepSuccess(saga, 2, "New inventory reserved");
        advanceExchangeSaga(saga, order, reason, 3);
    }

    @Transactional
    public void executeCreateReplacementOrder(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 3, "CREATE_REPLACEMENT_ORDER", "ACTION");

        OrderEntity replacement = new OrderEntity();
        replacement.setOrderNo("EX-" + order.getOrderNo());
        replacement.setStatus("DRAFT");
        replacement.setChannel(order.getChannel());
        replacement.setCustomerId(order.getCustomerId());
        replacement.setTotalAmount(order.getTotalAmount());
        replacement.setCurrency(order.getCurrency());
        OrderEntity saved = orderRepository.save(replacement);

        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        for (OrderItem item : items) {
            OrderItem newItem = new OrderItem();
            newItem.setOrderId(saved.getId());
            newItem.setSku(item.getSku());
            newItem.setName(item.getName());
            newItem.setCurrency(item.getCurrency());
            newItem.setLineTotal(item.getLineTotal());
            newItem.setQuantity(item.getQuantity());
            newItem.setUnitPrice(item.getUnitPrice());
            orderItemRepository.save(newItem);
        }

        recordOrderStatusChange(saved.getId(), null, "DRAFT", "Saga", "Exchange replacement order created");

        logStepSuccess(saga, 3, "Replacement order created: " + saved.getOrderNo());
        saga.setStatus("COMPLETED");
        saga.setCurrentStep(null);
        saga.setCurrentStepIndex(4);
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
    }

    @Transactional
    public void advanceExchangeSaga(SagaInstance saga, OrderEntity order, String reason, int nextStepIndex) {
        if (nextStepIndex >= ORDER_EXCHANGE_STEPS.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = ORDER_EXCHANGE_STEPS.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_OLD_INVENTORY" -> executeReleaseOldInventory(saga, order, reason);
            case "RESERVE_NEW_INVENTORY" -> executeReserveNewInventory(saga, order, reason);
            case "CREATE_REPLACEMENT_ORDER" -> executeCreateReplacementOrder(saga, order, reason);
        }
    }

    @Transactional
    public void triggerExchangeCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Exchange saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        List<Reservation> newReservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "RESERVED".equals(r.getStatus()) && r.getReservationNo().startsWith("EX"))
                .toList();
        for (Reservation r : newReservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
                stock.setReservedQty(stock.getReservedQty() - r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("CANCELLED");
            reservationRepository.save(r);
            logCompensationStep(saga, "RELEASE_NEW_INVENTORY", "Reservation " + r.getReservationNo() + " released");
        }

        List<Reservation> oldReservations = reservationRepository.findByOrderNo(order.getOrderNo()).stream()
                .filter(r -> r.getOrderNo().equals(order.getOrderNo()) && "EXCHANGED".equals(r.getStatus()))
                .toList();
        for (Reservation r : oldReservations) {
            Stock stock = stockRepository.findAll().stream()
                    .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                    .findFirst()
                    .orElse(null);
            if (stock != null) {
                stock.setAvailableQty(stock.getAvailableQty() - r.getQuantity());
                stockRepository.save(stock);
            }
            r.setStatus("CONFIRMED");
            reservationRepository.save(r);
            logCompensationStep(saga, "RE_RESERVE_OLD_INVENTORY", "Reservation " + r.getReservationNo() + " re-reserved");
        }

        saga.setStatus("COMPENSATED");
        saga.setCompletedAt(LocalDateTime.now());
        sagaInstanceRepository.save(saga);
    }

    public List<SagaStepDef> getSagaDefinition(String type) {
        return switch (type != null ? type : "ORDER_CHECKOUT") {
            case "ORDER_CANCEL" -> ORDER_CANCEL_STEPS;
            case "ORDER_RETURN" -> ORDER_RETURN_STEPS;
            case "ORDER_EXCHANGE" -> ORDER_EXCHANGE_STEPS;
            default -> ORDER_CHECKOUT_STEPS;
        };
    }

    public List<SagaStepDef> getSagaDefinition() {
        return ORDER_CHECKOUT_STEPS;
    }

    // ---- Saga Definition Management (Visual Designer) ----

    public List<SagaDefinition> listSagaDefinitions() {
        return sagaDefinitionRepository.findByActiveTrue();
    }

    public SagaDefinition getSagaDefinitionByType(String type) {
        return sagaDefinitionRepository.findBySagaType(type)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saga definition not found: " + type));
    }

    @Transactional
    public SagaDefinition saveSagaDefinition(String type, String yamlContent, String operator) {
        SagaDefinition def = sagaDefinitionRepository.findBySagaType(type).orElse(new SagaDefinition());
        def.setSagaType(type);
        def.setSagaName(type);
        def.setYamlContent(yamlContent);
        if (def.getId() == null) {
            def.setCreatedBy(operator);
        }
        def.setUpdatedBy(operator);
        def.setActive(true);
        def.setVersion((def.getVersion() != null ? def.getVersion() : 0) + 1);
        return sagaDefinitionRepository.save(def);
    }

    @Transactional
    public void deleteSagaDefinition(String type) {
        SagaDefinition def = sagaDefinitionRepository.findBySagaType(type)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saga definition not found: " + type));
        def.setActive(false);
        sagaDefinitionRepository.save(def);
    }
}
