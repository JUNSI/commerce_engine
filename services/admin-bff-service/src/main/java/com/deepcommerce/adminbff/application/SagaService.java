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
    private final com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient orderServiceClient;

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
        OrderEntity order = orderRepository.findById(orderId).orElse(null);
        String orderNo = order != null ? order.getOrderNo() : null;
        if (orderNo == null || orderNo.isBlank()) {
            // Orders created by the Commerce Runtime live in the runtime store, not the legacy admin table.
            Map<String, Object> runtimeOrder = orderServiceClient.getOrder(orderId);
            Object data = runtimeOrder != null ? runtimeOrder.get("data") : null;
            if (data instanceof Map<?, ?> runtimeData && runtimeData.get("orderNo") != null) {
                orderNo = String.valueOf(runtimeData.get("orderNo"));
            }
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        final String resolvedOrderNo = orderNo;

        // Check if saga already running
        sagaInstanceRepository.findByOrderNoAndStatusIn(resolvedOrderNo,
                        List.of("PENDING", "RUNNING", "COMPENSATING"))
                .ifPresent(s -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Saga already running for order");
                });

        // Delegate to orchestrator; the orchestrator is a conditional service in the 4-runtime topology.
        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", resolvedOrderNo);
        Map<String, Object> result;
        try {
            result = sagaOrchestratorClient.startSaga("place-order", payload).block();
        } catch (Exception e) {
            log.warn("Saga orchestrator start failed for order {}: {}", resolvedOrderNo, e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Saga orchestrator is unavailable. In the default topology checkout is driven by the Sales "
                            + "Workspace and payment-intent callbacks; enable the saga module only when the orchestrator is deployed.");
        }
        String orchestratorSagaId = result != null ? String.valueOf(result.get("sagaId")) : null;

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("place-order");
        saga.setSagaName("Order Checkout Saga");
        saga.setOrderNo(resolvedOrderNo);
        saga.setStatus(result != null ? String.valueOf(result.get("status")) : "RUNNING");
        saga.setOrchestratorSagaId(orchestratorSagaId);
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

    @Transactional
    public void advanceSaga(SagaInstance saga, OrderEntity order, int nextStepIndex) {
        List<SagaStepDef> steps = getExecutionSteps(saga.getSagaType());
        if (nextStepIndex >= steps.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            log.info("Saga {} completed for order {}", saga.getId(), order.getOrderNo());
            return;
        }

        SagaStepDef nextStep = steps.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        // Execute next step synchronously, with alias mapping for YAML-driven alignment
        switch (nextStep.name()) {
            case "RISK_DETECTION", "AntifraudCheck", "antifraud.Check", "evaluateRisk", "risk-evaluation"
                    -> executeRiskDetection(saga, order);
            case "CREATE_PAYMENT", "InitiatePayment", "payment.Initiate", "preauthorize", "payment-preauth"
                    -> executeCreatePayment(saga, order);
            case "INITIATE_PAYMENT"
                    -> executeInitiatePayment(saga, order);
            case "WAIT_CALLBACK", "AwaitPaymentCallback", "payment.callback" -> {
                logStepStart(saga, nextStepIndex, nextStep.name(), "ACTION");
                logStepSuccess(saga, nextStepIndex, "Waiting for external callback");
                saga.setStatus("WAITING_CALLBACK");
                sagaInstanceRepository.save(saga);
            }
            default -> {
                // YAML-driven step without a direct Java executor - auto-success and advance
                logStepStart(saga, nextStepIndex, nextStep.name(), "ACTION");
                log.info("[YAML-Driven] Step '{}' in saga type '{}' has no direct executor. Auto-success.",
                        nextStep.name(), saga.getSagaType());
                logStepSuccess(saga, nextStepIndex, "Auto-success (YAML-driven: " + nextStep.name() + ")");
                advanceSaga(saga, order, nextStepIndex + 1);
            }
        }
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

    @Transactional
    public SagaInstance handlePaymentCallback(String orderNo, boolean success) {
        SagaInstance saga = sagaInstanceRepository.findByOrderNoAndStatusIn(orderNo,
                        List.of("WAITING_CALLBACK", "RUNNING", "PAUSED_REVIEW"))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No active saga for order"));

        OrderEntity order = orderRepository.findAll().stream()
                .filter(o -> o.getOrderNo().equals(orderNo))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        Payment p = paymentRepository.findAll().stream()
                .filter(py -> py.getOrderNo().equals(orderNo) && "PAYING".equals(py.getStatus()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));

        // Delegate to orchestrator if linked
        if (saga.getOrchestratorSagaId() != null) {
            try {
                Long orchId = Long.valueOf(saga.getOrchestratorSagaId());
                sagaOrchestratorClient.resumeSaga(orchId).block();
            } catch (Exception e) {
                log.warn("Failed to resume orchestrator saga: {}", e.getMessage());
            }
        }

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
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if (!orderStateMachine.canTransition(order.getStatus(), "CANCELLED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Order cannot be cancelled from status: " + order.getStatus());
        }

        Map<String, Object> payload = Map.of("orderId", orderId, "orderNo", order.getOrderNo(), "reason", reason);
        Map<String, Object> result = sagaOrchestratorClient.startSaga("cancel-order", payload).block();
        String orchestratorSagaId = result != null ? String.valueOf(result.get("sagaId")) : null;

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("cancel-order");
        saga.setSagaName("Order Cancel Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus(result != null ? String.valueOf(result.get("status")) : "RUNNING");
        saga.setOrchestratorSagaId(orchestratorSagaId);
        saga.setStartedAt(LocalDateTime.now());
        return sagaInstanceRepository.save(saga);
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
        List<SagaStepDef> steps = getExecutionSteps(saga.getSagaType());
        if (nextStepIndex >= steps.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = steps.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_INVENTORY", "ReleaseInventory", "stockhold.ReleaseReturn", "releaseStock"
                    -> executeReleaseInventoryForCancel(saga, order, reason);
            case "CANCEL_ORDER", "CancelOrder", "order.Cancel", "cancelOrder"
                    -> executeCancelOrder(saga, order, reason);
            default -> {
                logStepStart(saga, nextStepIndex, nextStep.name(), "ACTION");
                log.info("[YAML-Driven] Step '{}' in saga type '{}' has no direct executor. Auto-success.",
                        nextStep.name(), saga.getSagaType());
                logStepSuccess(saga, nextStepIndex, "Auto-success (YAML-driven: " + nextStep.name() + ")");
                advanceCancelSaga(saga, order, reason, nextStepIndex + 1);
            }
        }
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
        Map<String, Object> result = sagaOrchestratorClient.startSaga("return-refund", payload).block();
        String orchestratorSagaId = result != null ? String.valueOf(result.get("sagaId")) : null;

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("return-refund");
        saga.setSagaName("Order Return Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus(result != null ? String.valueOf(result.get("status")) : "RUNNING");
        saga.setOrchestratorSagaId(orchestratorSagaId);
        saga.setStartedAt(LocalDateTime.now());
        return sagaInstanceRepository.save(saga);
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

    @Transactional
    public void executeRefundPayment(SagaInstance saga, OrderEntity order, String reason) {
        logStepStart(saga, 2, "REFUND_PAYMENT", "ACTION");
        List<Payment> payments = paymentRepository.findAll().stream()
                .filter(p -> p.getOrderNo().equals(order.getOrderNo()) && "SUCCESS".equals(p.getStatus()))
                .toList();

        for (Payment p : payments) {
            boolean refunded = false;
            if (p.getExternalPaymentId() != null) {
                Map<String, Object> remoteResult = paymentServiceClient.refundPayment(p.getExternalPaymentId(), p.getAmount(), reason);
                if (remoteResult != null && remoteResult.get("data") != null) {
                    refunded = true;
                    log.info("[Saga] Refund processed in payment-service: externalId={}", p.getExternalPaymentId());
                } else {
                    log.warn("[Saga] Failed to refund in payment-service for externalId={}, falling back to local", p.getExternalPaymentId());
                }
            }

            p.setStatus(refunded ? "REFUNDED" : "REFUNDING");
            paymentRepository.save(p);

            PaymentTransaction tx = new PaymentTransaction();
            tx.setPaymentId(p.getId());
            tx.setTxNo(p.getPaymentNo() + "-REFUND");
            tx.setType("REFUND");
            tx.setStatus(refunded ? "SUCCESS" : "PENDING");
            tx.setAmount(p.getAmount());
            tx.setCurrency(p.getCurrency());
            tx.setGatewayResponse(refunded ? "Refund processed via payment-service (mock)" : "Refund initiated in return saga (local)");
            paymentTransactionRepository.save(tx);
        }

        logStepSuccess(saga, 2, "Refund initiated" + (payments.stream().anyMatch(p -> p.getExternalPaymentId() != null) ? " via payment-service" : ""));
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
        List<SagaStepDef> steps = getExecutionSteps(saga.getSagaType());
        if (nextStepIndex >= steps.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = steps.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_INVENTORY", "ReleaseInventory", "stockhold.ReleaseReturn", "releaseStock"
                    -> executeReleaseInventoryForReturn(saga, order, reason);
            case "REFUND_PAYMENT", "RefundPayment", "refund", "payment.Refund"
                    -> executeRefundPayment(saga, order, reason);
            case "CLOSE_ORDER", "CloseOrder", "return.Close", "closeOrder"
                    -> executeCloseOrderForReturn(saga, order, reason);
            default -> {
                logStepStart(saga, nextStepIndex, nextStep.name(), "ACTION");
                log.info("[YAML-Driven] Step '{}' in saga type '{}' has no direct executor. Auto-success.",
                        nextStep.name(), saga.getSagaType());
                logStepSuccess(saga, nextStepIndex, "Auto-success (YAML-driven: " + nextStep.name() + ")");
                advanceReturnSaga(saga, order, reason, nextStepIndex + 1);
            }
        }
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
        Map<String, Object> result = sagaOrchestratorClient.startSaga("exchange-order", payload).block();
        String orchestratorSagaId = result != null ? String.valueOf(result.get("sagaId")) : null;

        SagaInstance saga = new SagaInstance();
        saga.setSagaType("exchange-order");
        saga.setSagaName("Order Exchange Saga");
        saga.setOrderNo(order.getOrderNo());
        saga.setStatus(result != null ? String.valueOf(result.get("status")) : "RUNNING");
        saga.setOrchestratorSagaId(orchestratorSagaId);
        saga.setStartedAt(LocalDateTime.now());
        return sagaInstanceRepository.save(saga);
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
        List<SagaStepDef> steps = getExecutionSteps(saga.getSagaType());
        if (nextStepIndex >= steps.size()) {
            saga.setStatus("COMPLETED");
            saga.setCurrentStep(null);
            saga.setCurrentStepIndex(nextStepIndex);
            saga.setCompletedAt(LocalDateTime.now());
            sagaInstanceRepository.save(saga);
            return;
        }
        SagaStepDef nextStep = steps.get(nextStepIndex);
        saga.setCurrentStep(nextStep.name());
        saga.setCurrentStepIndex(nextStepIndex);
        sagaInstanceRepository.save(saga);

        switch (nextStep.name()) {
            case "RELEASE_OLD_INVENTORY", "ReleaseOldInventory"
                    -> executeReleaseOldInventory(saga, order, reason);
            case "RESERVE_NEW_INVENTORY", "ReserveNewInventory", "reReserve"
                    -> executeReserveNewInventory(saga, order, reason);
            case "CREATE_REPLACEMENT_ORDER", "CreateReplacementOrder", "createReplacementOrder"
                    -> executeCreateReplacementOrder(saga, order, reason);
            default -> {
                logStepStart(saga, nextStepIndex, nextStep.name(), "ACTION");
                log.info("[YAML-Driven] Step '{}' in saga type '{}' has no direct executor. Auto-success.",
                        nextStep.name(), saga.getSagaType());
                logStepSuccess(saga, nextStepIndex, "Auto-success (YAML-driven: " + nextStep.name() + ")");
                advanceExchangeSaga(saga, order, reason, nextStepIndex + 1);
            }
        }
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
        String sagaType = type != null ? type : "ORDER_CHECKOUT";
        // 优先从数据库 YAML 解析（展示层与执行层对齐）
        var dbDef = sagaDefinitionRepository.findBySagaType(sagaType);
        if (dbDef.isPresent() && dbDef.get().getYamlContent() != null) {
            SagaYamlParser.ParsedSaga parsed = SagaYamlParser.parse(dbDef.get().getYamlContent());
            if (parsed != null && parsed.getSteps() != null && !parsed.getSteps().isEmpty()) {
                return parsed.getSteps().stream()
                        .map(s -> new SagaStepDef(
                                s.getName(),
                                s.getNotes() != null ? s.getNotes() : s.getName(),
                                s.getType() != null ? s.getType().toUpperCase() : "ACTION"))
                        .toList();
            }
        }
        // Fallback to hardcoded definitions
        return switch (sagaType) {
            case "ORDER_CANCEL" -> ORDER_CANCEL_STEPS;
            case "ORDER_RETURN" -> ORDER_RETURN_STEPS;
            case "ORDER_EXCHANGE" -> ORDER_EXCHANGE_STEPS;
            default -> ORDER_CHECKOUT_STEPS;
        };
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
        switch (stepName) {
            // Place-order saga steps
            case "CreateCart", "create_order", "CreateDraftOrder" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Cart created (stub)");
            }
            case "RESERVE_INVENTORY", "ReserveStock", "stockhold.Create", "reserveStock", "Inventory-reserve" -> executeReserveInventory(saga, order);
            case "AddressReachability", "logistics.AddressCheck" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Address validated (stub)");
            }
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
            case "WAIT_CALLBACK", "AwaitPaymentCallback", "payment.callback" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Waiting for external callback");
                saga.setStatus("WAITING_CALLBACK");
                sagaInstanceRepository.save(saga);
            }
            case "ConfirmOrder", "order.Confirm", "order-confirm" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                if (orderStateMachine.canTransition(order.getStatus(), "CONFIRMED")) {
                    String fromStatus = order.getStatus();
                    order.setStatus("CONFIRMED");
                    orderRepository.save(order);
                    recordOrderStatusChange(order.getId(), fromStatus, "CONFIRMED", "Saga", "Order confirmed by saga");
                }
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Order confirmed");
            }
            case "HandoffToOms", "publish(order.handoff.request)", "NOTIFY_OMS" -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                logStepSuccess(saga, saga.getCurrentStepIndex(), "OMS handoff dispatched (stub)");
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
            // Generic fallback
            default -> {
                logStepStart(saga, saga.getCurrentStepIndex(), stepName, "ACTION");
                log.info("[Stub] Step {} has no executor mapping, auto-success", stepName);
                logStepSuccess(saga, saga.getCurrentStepIndex(), "Auto-success (no executor)");
            }
        }
    }

    private List<SagaStepDef> getExecutionSteps(String sagaType) {
        var dbDef = sagaDefinitionRepository.findBySagaType(sagaType);
        if (dbDef.isPresent() && dbDef.get().getYamlContent() != null) {
            SagaYamlParser.ParsedSaga parsed = SagaYamlParser.parse(dbDef.get().getYamlContent());
            if (parsed != null && parsed.getSteps() != null && !parsed.getSteps().isEmpty()) {
                return parsed.getSteps().stream()
                        .map(s -> new SagaStepDef(s.getName(), s.getNotes() != null ? s.getNotes() : s.getName(), s.getType() != null ? s.getType().toUpperCase() : "ACTION"))
                        .toList();
            }
        }
        return switch (sagaType) {
            case "ORDER_CANCEL" -> ORDER_CANCEL_STEPS;
            case "ORDER_RETURN" -> ORDER_RETURN_STEPS;
            case "ORDER_EXCHANGE" -> ORDER_EXCHANGE_STEPS;
            default -> ORDER_CHECKOUT_STEPS;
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
