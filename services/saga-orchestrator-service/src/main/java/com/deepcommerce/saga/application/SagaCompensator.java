package com.deepcommerce.saga.application;

import com.deepcommerce.proto.inventory.ReleaseRequest;
import com.deepcommerce.proto.inventory.ReserveRequest;
import com.deepcommerce.proto.order.CancelDraftRequest;
import com.deepcommerce.proto.payment.CancelPreauthRequest;
import com.deepcommerce.proto.payment.CloseRequest;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import com.deepcommerce.saga.infrastructure.grpc.SagaGrpcClients;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class SagaCompensator {
    private final SagaStepRepository sagaStepRepository;
    private final SagaGrpcClients grpcClients;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${adapter.admin-bff.base-url:http://localhost:8104}")
    private String adminBffBaseUrl;

    public void compensate(SagaInstance instance, Integer upToStepIndex) {
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        Collections.reverse(steps);

        int limitIndex = upToStepIndex != null ? upToStepIndex : steps.size();

        for (SagaStep step : steps) {
            if (step.getStepOrder() >= limitIndex) {
                continue;
            }
            if (Boolean.TRUE.equals(step.getCompensated()) || "PENDING".equals(step.getStatus()) || "EXECUTING".equals(step.getStatus())) {
                continue;
            }
            if (step.getCompensateAction() == null) {
                log.info("Step {} has no compensation action, skipping", step.getStepName());
                continue;
            }
            try {
                // A simulated step never acquired real resources. Do not dispatch its inverse.
                if (!Boolean.TRUE.equals(instance.getDryRun())) {
                    compensateStep(instance, step);
                }
                step.setCompensated(true);
                step.setStatus("COMPENSATED");
                sagaStepRepository.save(step);
                log.info("Compensated step {} for saga {} using action {}",
                        step.getStepName(), instance.getSagaKey(), step.getCompensateAction());
            } catch (Exception e) {
                step.setStatus("COMPENSATION_FAILED");
                step.setErrorMsg(e.getMessage());
                sagaStepRepository.save(step);
                log.error("Compensation failed for step {} saga {}: {}", step.getStepName(), instance.getSagaKey(), e.getMessage());
            }
        }

        boolean allCompensated = steps.stream()
                .filter(s -> !"PENDING".equals(s.getStatus()) && !"EXECUTING".equals(s.getStatus()))
                .allMatch(s -> Boolean.TRUE.equals(s.getCompensated()) || s.getCompensateAction() == null);
        instance.setStatus(allCompensated ? SagaStatus.COMPENSATED.name() : SagaStatus.FAILED.name());
        instance.setCompletedAt(LocalDateTime.now());
    }

    private void compensateStep(SagaInstance instance, SagaStep step) {
        log.info("Compensating step {} for saga {} on service {} with action {}",
                step.getStepName(), instance.getSagaKey(), step.getServiceName(), step.getCompensateAction());

        // P2: OMS handoff compensation
        if ("NOTIFY_OMS".equals(step.getStepName())) {
            compensateOmsHandoff(instance, step);
            return;
        }

        if (step.getServiceName() == null) {
            log.info("[Stub] Multi-service compensation for {}: {}", step.getStepName(), step.getCompensateAction());
            return;
        }

        String action = step.getCompensateAction();
        switch (step.getServiceName()) {
            case "order-service" -> {
                if (action != null && (action.contains("cancel") || action.contains("rollback"))) {
                    grpcClients.order().cancelDraft(CancelDraftRequest.newBuilder()
                            .setOrderId(instance.getSagaKey()).build());
                    log.info("Compensated order-service.cancelDraft for {}", instance.getSagaKey());
                } else {
                    log.info("[Stub] Compensating order-service.{} for {}", action, instance.getSagaKey());
                }
            }
            case "inventory-service" -> {
                if (action != null && (action.contains("release") || action.contains("rollbackReversal"))) {
                    grpcClients.inventory().release(ReleaseRequest.newBuilder()
                            .setReservationId("res-" + instance.getSagaKey()).build());
                    log.info("Compensated inventory-service.release for {}", instance.getSagaKey());
                } else if (action != null && action.contains("reserve")) {
                    grpcClients.inventory().reserve(ReserveRequest.newBuilder()
                            .setSkuId("sku-001").setQuantity(1).setSource("COMPENSATION").build());
                    log.info("Compensated inventory-service.reserve for {}", instance.getSagaKey());
                } else {
                    log.info("[Stub] Compensating inventory-service.{} for {}", action, instance.getSagaKey());
                }
            }
            case "payment-service" -> {
                if (action != null && (action.contains("cancelPreauth") || action.contains("close"))) {
                    grpcClients.payment().cancelPreauth(CancelPreauthRequest.newBuilder()
                            .setPaymentId("pay-" + instance.getSagaKey()).build());
                    log.info("Compensated payment-service.cancelPreauth for {}", instance.getSagaKey());
                } else if (action != null && action.contains("closePayment")) {
                    grpcClients.payment().close(CloseRequest.newBuilder()
                            .setPaymentId("pay-" + instance.getSagaKey()).build());
                    log.info("Compensated payment-service.close for {}", instance.getSagaKey());
                } else {
                    log.info("[Stub] Compensating payment-service.{} for {}", action, instance.getSagaKey());
                }
            }
            case "care-service" -> {
                if (action != null && action.contains("rollbackExchange")) {
                    grpcClients.care().rollbackExchange(
                            com.deepcommerce.proto.care.RollbackExchangeRequest.newBuilder()
                                    .setOrderId(instance.getSagaKey())
                                    .setReason("Saga compensation")
                                    .build());
                    log.info("Compensated care-service.rollbackExchange for {}", instance.getSagaKey());
                } else if (action != null && action.contains("rollbackReturn")) {
                    grpcClients.care().rollbackReturn(
                            com.deepcommerce.proto.care.RollbackReturnRequest.newBuilder()
                                    .setOrderId(instance.getSagaKey())
                                    .setReason("Saga compensation")
                                    .build());
                    log.info("Compensated care-service.rollbackReturn for {}", instance.getSagaKey());
                } else {
                    log.info("[Stub] Compensating care-service.{} for {}", action, instance.getSagaKey());
                }
            }
            case "cart-service" -> {
                String cartId = instance.getSagaKey();
                String payload = instance.getPayload();
                if (payload != null && !payload.isBlank()) {
                    try {
                        Map<String, Object> payloadMap = objectMapper.readValue(payload, Map.class);
                        if (payloadMap.get("cartId") != null) cartId = payloadMap.get("cartId").toString();
                    } catch (Exception e) {
                        log.warn("Failed to parse saga payload for compensation {}: {}", instance.getSagaKey(), e.getMessage());
                    }
                }
                grpcClients.cart().close(
                        com.deepcommerce.proto.cart.CloseRequest.newBuilder()
                                .setCartId(cartId)
                                .build());
                log.info("Compensated cart-service.close cartId={} for {}", cartId, instance.getSagaKey());
            }
            case "adapter-service" -> compensateOmsHandoff(instance, step);
            default -> log.warn("No compensation handler for service {}", step.getServiceName());
        }
    }

    private void compensateOmsHandoff(SagaInstance instance, SagaStep step) {
        String orderNo = instance.getSagaKey();
        String vendor = "oms-baison";

        String payload = instance.getPayload();
        if (payload != null && !payload.isBlank()) {
            try {
                Map<String, Object> payloadMap = objectMapper.readValue(payload, Map.class);
                if (payloadMap.get("orderNo") != null) {
                    orderNo = payloadMap.get("orderNo").toString();
                }
                if (payloadMap.get("vendor") != null) {
                    vendor = payloadMap.get("vendor").toString();
                }
            } catch (Exception e) {
                log.warn("Failed to parse saga payload for compensation {}: {}", instance.getSagaKey(), e.getMessage());
            }
        }
        // Fallback: actionType may contain vendor hint
        String actionType = step.getActionType();
        if (actionType != null && actionType.contains("=")) {
            String[] parts = actionType.split("=");
            if (parts.length == 2) {
                vendor = parts[1].trim();
            }
        }

        if (orderNo == null || orderNo.isBlank()) {
            log.warn("Cannot compensate NOTIFY_OMS for saga {}: orderNo is null", instance.getSagaKey());
            return;
        }
        String url = adminBffBaseUrl + "/admin/api/v1/adapters/" + vendor + "/cancel";
        Map<String, Object> request = Map.of("orderNo", orderNo);
        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(url, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful()) {
                log.info("OMS cancel compensation successful for saga {} order {} vendor {}",
                        instance.getSagaKey(), orderNo, vendor);
            } else {
                log.warn("OMS cancel compensation returned HTTP {} for saga {}",
                        response.getStatusCode(), instance.getSagaKey());
            }
        } catch (Exception e) {
            log.error("OMS cancel compensation failed for saga {}: {}", instance.getSagaKey(), e.getMessage());
        }
    }
}
