package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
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
    private final com.deepcommerce.adminbff.infrastructure.client.SagaOrchestratorClient sagaOrchestratorClient;
    private final com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient paymentServiceClient;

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

    @Transactional
    public SagaInstance startOrderSaga(Long orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        // Check if saga already running
        sagaInstanceRepository.findByOrderNoAndStatusIn(order.getOrderNo(),
                        List.of("PENDING", "RUNNING", "IN_PROGRESS", "PAUSED", "COMPENSATING",
                                "WAITING_CALLBACK", "PAUSED_REVIEW"))
                .ifPresent(s -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Saga already running for order");
                });

        // Delegate to orchestrator
        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", order.getOrderNo());
        return startRemoteSaga(order, "place-order", "Order Checkout Saga", payload);
    }

    private SagaInstance startRemoteSaga(OrderEntity order, String type, String name, Map<String, Object> payload) {
        var receipt = sagaOrchestratorClient.startSaga(type, payload).blockOptional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Missing saga start receipt"));
        SagaInstance saga = new SagaInstance();
        saga.setSagaType(type);
        saga.setSagaName(name);
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus(receipt.status());
        saga.setOrchestratorSagaId(Long.toString(receipt.sagaId()));
        saga.setStartedAt(LocalDateTime.now());
        return sagaInstanceRepository.save(saga);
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

        String paymentMethod = order.getPaymentMethod() != null ? order.getPaymentMethod() : "ALIPAY";
        Map<String, Object> request = Map.of(
            "orderNo", order.getOrderNo(),
            "amount", order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO,
            "currency", order.getCurrency() != null ? order.getCurrency() : "CNY",
            "paymentMethod", paymentMethod
        );
        Map<String, Object> remoteResult = paymentServiceClient.createPayment(request);
        Long externalPaymentId = null;
        String externalPaymentNo = null;
        if (remoteResult != null && remoteResult.get("data") != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
            externalPaymentId = data.get("id") instanceof Number n ? n.longValue() : null;
            externalPaymentNo = data.get("paymentNo") != null ? data.get("paymentNo").toString() : null;
            log.info("[Saga] Payment created in payment-service: id={}, paymentNo={}", externalPaymentId, externalPaymentNo);
        } else {
            log.warn("[Saga] Failed to create payment in payment-service, falling back to local only");
        }

        Payment p = new Payment();
        p.setPaymentNo(externalPaymentNo != null ? externalPaymentNo : "PAY" + System.currentTimeMillis());
        p.setOrderNo(order.getOrderNo());
        p.setAmount(order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO);
        p.setCurrency(order.getCurrency());
        p.setStatus("CREATED");
        p.setPaymentMethod(paymentMethod);
        p.setExternalPaymentId(externalPaymentId);
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX001");
        tx.setType("CREATE");
        tx.setStatus(externalPaymentId != null ? "SUCCESS" : "PENDING");
        tx.setAmount(saved.getAmount());
        tx.setCurrency(saved.getCurrency());
        tx.setGatewayResponse(externalPaymentId != null ? "Payment created via payment-service" : "Payment created in saga (local only)");
        paymentTransactionRepository.save(tx);

        logStepSuccess(saga, 2, "Payment created: " + saved.getPaymentNo() + (externalPaymentId != null ? " (external: " + externalPaymentId + ")" : ""));
        advanceSaga(saga, order, 3);
    }

    @Transactional
    public void executeInitiatePayment(SagaInstance saga, OrderEntity order) {
        logStepStart(saga, 3, "INITIATE_PAYMENT", "ACTION");

        Payment p = paymentRepository.findAll().stream()
                .filter(py -> py.getOrderNo().equals(order.getOrderNo()) && "CREATED".equals(py.getStatus()))
                .findFirst()
                .orElse(null);

        if (p == null) {
            logStepFail(saga, 3, "Payment not found");
            triggerCompensation(saga, order);
            return;
        }

        boolean initiated = false;
        if (p.getExternalPaymentId() != null) {
            String provider = p.getPaymentMethod() != null ? p.getPaymentMethod().toLowerCase() : "alipay";
            Map<String, Object> remoteResult = paymentServiceClient.initiatePayment(p.getExternalPaymentId(), provider);
            if (remoteResult != null && remoteResult.get("data") != null) {
                initiated = true;
                log.info("[Saga] Payment initiated in payment-service: externalId={}, provider={}", p.getExternalPaymentId(), provider);
            } else {
                log.warn("[Saga] Failed to initiate payment in payment-service for externalId={}, falling back to local", p.getExternalPaymentId());
            }
        }

        p.setStatus("PAYING");
        paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(p.getId());
        tx.setTxNo(p.getPaymentNo() + "-TX002");
        tx.setType("INITIATE");
        tx.setStatus(initiated ? "SUCCESS" : "PENDING");
        tx.setAmount(p.getAmount());
        tx.setCurrency(p.getCurrency());
        tx.setGatewayResponse(initiated ? "Gateway initiated via payment-service (mock)" : "Gateway redirect issued (local)");
        paymentTransactionRepository.save(tx);

        logStepSuccess(saga, 3, "Payment initiated" + (initiated ? " via payment-service" : ""));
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

        if (!"PAUSED_REVIEW".equals(saga.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Saga is not in review pause state");
        }

        OrderEntity order = orderRepository.findAll().stream()
                .filter(o -> o.getOrderNo().equals(saga.getOrderNo()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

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

    private static ResponseStatusException unsupportedStep() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "No executor for this saga step");
    }

    private void waitForCallback(SagaInstance saga, String name) {
        logStepStart(saga, saga.getCurrentStepIndex(), name, "ACTION");
        saga.setStatus("WAITING_CALLBACK");
        sagaInstanceRepository.save(saga);
    }

    private void advance(SagaInstance saga, int index, java.util.function.Function<String, Runnable> resolve) {
        List<SagaStepDef> steps = getExecutionSteps(saga.getSagaType());
        if (index < 0 || index > steps.size() || "WAITING_CALLBACK".equals(saga.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid saga progression");
        }
        if (index == steps.size()) {
            String last = steps.get(index - 1).name();
            var receipts = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId()).stream()
                    .filter(step -> Integer.valueOf(index - 1).equals(step.getSequence()))
                    .toList();
            if (receipts.size() != 1 || !last.equals(receipts.get(0).getStepName())
                    || !"SUCCESS".equals(receipts.get(0).getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Final step is unconfirmed");
            }
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(index);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        // Resolve before moving the cursor: a missing handler is not a completed command.
        String name = steps.get(index).name();
        Runnable command = resolve.apply(name);
        saga.setCurrentStep(name);
        saga.setCurrentStepIndex(index);
        sagaInstanceRepository.save(saga);
        command.run();
    }

    @Transactional
    public void advanceSaga(SagaInstance saga, OrderEntity order, int nextStepIndex) {
        advance(saga, nextStepIndex, name -> switch (name) {
            case "RISK_DETECTION", "AntifraudCheck", "antifraud.Check", "evaluateRisk", "risk-evaluation"
                    -> () -> executeRiskDetection(saga, order);
            case "CREATE_PAYMENT", "InitiatePayment", "payment.Initiate", "preauthorize", "payment-preauth"
                    -> () -> executeCreatePayment(saga, order);
            case "INITIATE_PAYMENT"
                    -> () -> executeInitiatePayment(saga, order);
            case "WAIT_CALLBACK", "AwaitPaymentCallback", "payment.callback"
                    -> () -> waitForCallback(saga, name);
            default -> throw unsupportedStep();
        });
    }

    @Transactional
    public void triggerCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        // Compensate payment
        List<Payment> payments = paymentRepository.findAll().stream()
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
        List<Reservation> reservations = reservationRepository.findAll().stream()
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
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if (!orderStateMachine.canTransition(order.getStatus(), "CANCELLED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order cannot be cancelled from status: " + order.getStatus());
        }

        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", order.getOrderNo(), "reason", reason);
        return startRemoteSaga(order, "cancel-order", "Order Cancel Saga", payload);
    }

    @Transactional
    public void executeCancelPayment(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 0, "CANCEL_PAYMENT", "ACTION");
        List<Payment> payments = paymentRepository.findAll().stream()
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
        List<Reservation> reservations = reservationRepository.findAll().stream()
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
        advance(saga, nextStepIndex, name -> switch (name) {
            case "RELEASE_INVENTORY", "ReleaseInventory", "stockhold.ReleaseReturn", "releaseStock"
                    -> () -> executeReleaseInventoryForCancel(saga, order, reason);
            case "CANCEL_ORDER", "CancelOrder", "order.Cancel", "cancelOrder"
                    -> () -> executeCancelOrder(saga, order, reason);
            default -> throw unsupportedStep();
        });
    }

    // ========== Return Order Saga ==========
    @Transactional
    public SagaInstance startReturnSaga(Long orderId, String reason) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if (!"DELIVERED".equals(order.getStatus()) && !"SHIPPED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order must be DELIVERED or SHIPPED to initiate return, current: " + order.getStatus());
        }

        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", order.getOrderNo(), "reason", reason);
        return startRemoteSaga(order, "return-refund", "Order Return Saga", payload);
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
        List<Reservation> reservations = reservationRepository.findAll().stream()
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

    private void requireActiveReturn(SagaInstance saga, OrderEntity order) {
        if (saga.getId() == null || !"RUNNING".equals(saga.getStatus())
                || !("ORDER_RETURN".equals(saga.getSagaType()) || "return-refund".equals(saga.getSagaType()))
                || order.getOrderNo() == null || order.getOrderNo().isBlank()
                || !order.getOrderNo().equals(saga.getOrderNo())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid return context");
        }
    }

    @Transactional
    public void executeRefundPayment(SagaInstance saga, OrderEntity order, String reason) {
        requireActiveReturn(saga, order);
        logStepStart(saga, 2, "REFUND_PAYMENT", "ACTION");
        List<Payment> related = paymentRepository.findByOrderNo(order.getOrderNo());
        if (related.stream().anyMatch(p -> "REFUNDING".equals(p.getStatus())
                || "PARTIAL_REFUNDED".equals(p.getStatus()) || "PENDING".equals(p.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unresolved return payment");
        }
        List<Payment> payments = related.stream()
                .filter(p -> "SUCCESS".equals(p.getStatus()))
                .toList();
        if (payments.isEmpty() || payments.stream().map(Payment::getExternalPaymentId).distinct().count() != payments.size()
                || payments.stream().anyMatch(p -> p.getExternalPaymentId() == null
                || p.getExternalPaymentId() <= 0 || !java.util.Objects.equals(order.getOrderNo(), p.getOrderNo()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Unverified return payment");
        }

        for (Payment p : payments) {
            paymentServiceClient.refundForReturn(p.getExternalPaymentId(), p.getPaymentNo(),
                    order.getOrderNo(), p.getAmount(), p.getCurrency(), reason, saga.getId());
            p.setStatus("REFUNDED");
            paymentRepository.save(p);

            PaymentTransaction tx = new PaymentTransaction();
            tx.setPaymentId(p.getId());
            tx.setTxNo(p.getPaymentNo() + "-REFUND");
            tx.setType("REFUND");
            tx.setStatus("SUCCESS");
            tx.setAmount(p.getAmount());
            tx.setCurrency(p.getCurrency());
            tx.setGatewayResponse("Refund confirmed by payment-service");
            paymentTransactionRepository.save(tx);
        }

        logStepSuccess(saga, 2, "Refund confirmed by payment-service");
        advanceReturnSaga(saga, order, reason, 3);
    }

    @Transactional
    public void executeCloseOrderForReturn(SagaInstance saga, OrderEntity order, String reason) {
        requireActiveReturn(saga, order);
        var receipts = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId()).stream()
                .filter(row -> Integer.valueOf(2).equals(row.getSequence()))
                .toList();
        if (receipts.size() != 1 || !"REFUND_PAYMENT".equals(receipts.get(0).getStepName())
                || !"SUCCESS".equals(receipts.get(0).getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Refund not confirmed");
        }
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
        advance(saga, nextStepIndex, name -> switch (name) {
            case "RELEASE_INVENTORY", "ReleaseInventory", "stockhold.ReleaseReturn", "releaseStock"
                    -> () -> executeReleaseInventoryForReturn(saga, order, reason);
            case "REFUND_PAYMENT", "RefundPayment", "refund", "payment.Refund"
                    -> () -> executeRefundPayment(saga, order, reason);
            case "CLOSE_ORDER", "CloseOrder", "return.Close", "closeOrder"
                    -> () -> executeCloseOrderForReturn(saga, order, reason);
            default -> throw unsupportedStep();
        });
    }

    @Transactional
    public void triggerReturnCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Return saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        List<Reservation> reservations = reservationRepository.findAll().stream()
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
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if (!"DELIVERED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order must be DELIVERED to initiate exchange, current: " + order.getStatus());
        }

        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", order.getOrderNo(), "reason", reason);
        return startRemoteSaga(order, "exchange-order", "Order Exchange Saga", payload);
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
        List<Reservation> reservations = reservationRepository.findAll().stream()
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
        replacement.setCustomerId(order.getCustomerId());
        replacement.setTotalAmount(order.getTotalAmount());
        replacement.setCurrency(order.getCurrency());
        OrderEntity saved = orderRepository.save(replacement);

        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
        for (OrderItem item : items) {
            OrderItem newItem = new OrderItem();
            newItem.setOrderId(saved.getId());
            newItem.setSku(item.getSku());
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
        advance(saga, nextStepIndex, name -> switch (name) {
            case "RELEASE_OLD_INVENTORY", "ReleaseOldInventory"
                    -> () -> executeReleaseOldInventory(saga, order, reason);
            case "RESERVE_NEW_INVENTORY", "ReserveNewInventory", "reReserve"
                    -> () -> executeReserveNewInventory(saga, order, reason);
            case "CREATE_REPLACEMENT_ORDER", "CreateReplacementOrder", "createReplacementOrder"
                    -> () -> executeCreateReplacementOrder(saga, order, reason);
            default -> throw unsupportedStep();
        });
    }

    @Transactional
    public void triggerExchangeCompensation(SagaInstance saga, OrderEntity order) {
        saga.setStatus("COMPENSATING");
        sagaInstanceRepository.save(saga);
        log.info("Exchange saga {} starting compensation for order {}", saga.getId(), order.getOrderNo());

        List<Reservation> newReservations = reservationRepository.findAll().stream()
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

        List<Reservation> oldReservations = reservationRepository.findAll().stream()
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
        return getExecutionSteps(type == null ? "ORDER_CHECKOUT" : type);
    }

    public List<SagaStepDef> getSagaDefinition() {
        return getSagaDefinition("ORDER_CHECKOUT");
    }

    /**
     * 动态执行 Saga 步骤：将 YAML 中定义的步骤名称映射到已有的执行方法。
     * 这是实现"设计即执行"的关键——展示层 YAML 与执行层逻辑对齐。
     */
    @Transactional
    public void executeStepByName(SagaInstance saga, OrderEntity order, String stepName) {
        if (stepName == null || stepName.isBlank() || "WAITING_CALLBACK".equals(saga.getStatus())) {
            throw unsupportedStep();
        }
        switch (stepName) {
            // Place-order saga steps
            case "RESERVE_INVENTORY", "ReserveStock", "stockhold.Create", "reserveStock", "Inventory-reserve" -> executeReserveInventory(saga, order);

            case "ComplianceValidation", "compliance.Validate", "compliance-check", "complianceCheck" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                ComplianceService.ComplianceResult compliance = complianceService.check(order);
                if (compliance.decision() == ComplianceService.Decision.BLOCK) {
                    logStepFail(saga, saga.getCurrentStepIndex(), "Compliance blocked: " + compliance.triggeredRule());
                    triggerCompensation(saga, order);
                    return;
                }
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Compliance passed");
            }
            case "RISK_DETECTION", "AntifraudCheck", "antifraud.Check", "evaluateRisk", "risk-evaluation" -> executeRiskDetection(saga, order);
            case "CREATE_PAYMENT", "InitiatePayment", "payment.Initiate", "preauthorize", "payment-preauth" -> executeCreatePayment(saga, order);
            case "INITIATE_PAYMENT" -> executeInitiatePayment(saga, order);
            case "WAIT_CALLBACK", "AwaitPaymentCallback", "payment.callback" -> waitForCallback(saga, stepName);
            case "ConfirmOrder", "order.Confirm", "order-confirm" -> {
                if (!orderStateMachine.canTransition(order.getStatus(), "CONFIRMED")) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Order cannot be confirmed");
                }
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                String fromStatus = order.getStatus();
                order.setStatus("CONFIRMED");
                orderRepository.save(order);
                recordOrderStatusChange(order.getId(), fromStatus, "CONFIRMED", "Saga", "Order confirmed by saga");
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Order confirmed");
            }

            // Cancel saga steps
            case "CANCEL_PAYMENT", "CancelPayment" -> executeCancelPayment(saga, order, "Saga cancel");
            case "RELEASE_INVENTORY", "ReleaseInventory", "stockhold.ReleaseReturn", "releaseStock" -> executeReleaseInventoryForCancel(saga, order, "Saga cancel");
            case "CANCEL_ORDER", "CancelOrder", "order.Cancel", "cancelOrder" -> executeCancelOrder(saga, order, "Saga cancel");
            // Return saga steps
            case "VALIDATE_RETURN", "ValidateReturn", "validateReturn", "return.Validate" -> executeValidateReturn(saga, order, "Saga return");
            case "REFUND_PAYMENT", "RefundPayment", "refund", "payment.Refund" -> executeRefundPayment(saga, order, "Saga return");
            case "CLOSE_ORDER", "CloseOrder", "return.Close", "closeOrder" -> executeCloseOrderForReturn(saga, order, "Saga return");
            // Exchange saga steps
            case "VALIDATE_EXCHANGE", "ValidateExchange", "validateExchange", "CheckExchangeEligibility" -> executeValidateExchange(saga, order, "Saga exchange");
            case "RELEASE_OLD_INVENTORY", "ReleaseOldInventory" -> executeReleaseOldInventory(saga, order, "Saga exchange");
            case "RESERVE_NEW_INVENTORY", "ReserveNewInventory", "reReserve" -> executeReserveNewInventory(saga, order, "Saga exchange");
            case "CREATE_REPLACEMENT_ORDER", "CreateReplacementOrder", "createReplacementOrder" -> executeCreateReplacementOrder(saga, order, "Saga exchange");
            default -> throw unsupportedStep();
        }
    }

    private List<SagaStepDef> getExecutionSteps(String sagaType) {
        if (sagaType == null || sagaType.isBlank()) throw unsupportedStep();
        var definition = sagaDefinitionRepository.findBySagaType(sagaType);
        if (definition.isPresent()) {
            var def = definition.get();
            if (!Boolean.TRUE.equals(def.getActive()) || def.getYamlContent() == null) throw unsupportedStep();
            SagaYamlParser.ParsedSaga parsed;
            try {
                parsed = SagaYamlParser.parse(def.getYamlContent());
            } catch (org.yaml.snakeyaml.error.YAMLException | ClassCastException | IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid saga definition");
            }
            if (parsed == null || (parsed.getType() != null && !sagaType.equals(parsed.getType()))
                    || parsed.getSteps().isEmpty()
                    || parsed.getSteps().stream().anyMatch(step -> step.getName() == null || step.getName().isBlank())) {
                throw unsupportedStep();
            }
            return parsed.getSteps().stream()
                    .map(step -> new SagaStepDef(step.getName(),
                            step.getNotes() != null ? step.getNotes() : step.getName(),
                            step.getType() != null ? step.getType().toUpperCase(java.util.Locale.ROOT) : "ACTION"))
                    .toList();
        }
        return switch (sagaType) {
            case "ORDER_CHECKOUT", "place-order" -> ORDER_CHECKOUT_STEPS;
            case "ORDER_CANCEL", "cancel-order" -> ORDER_CANCEL_STEPS;
            case "ORDER_RETURN", "return-refund" -> ORDER_RETURN_STEPS;
            case "ORDER_EXCHANGE", "exchange-order" -> ORDER_EXCHANGE_STEPS;
            default -> throw unsupportedStep();
        };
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
