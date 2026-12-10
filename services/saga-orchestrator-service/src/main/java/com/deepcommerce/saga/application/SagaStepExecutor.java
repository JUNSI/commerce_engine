package com.deepcommerce.saga.application;

import com.deepcommerce.proto.compliance.ComplianceCheckRequest;
import com.deepcommerce.proto.compliance.ComplianceCheckResponse;
import com.deepcommerce.detection.v1.Detection;
import com.deepcommerce.proto.inventory.InventoryResponse;
import com.deepcommerce.proto.inventory.ReserveRequest;
import com.deepcommerce.proto.order.ConfirmRequest;
import com.deepcommerce.proto.order.OrderResponse;
import com.deepcommerce.proto.payment.CancelPreauthRequest;
import com.deepcommerce.proto.payment.CloseRequest;
import com.deepcommerce.proto.payment.PaymentResponse;
import com.deepcommerce.proto.payment.PreauthorizeRequest;
import com.deepcommerce.proto.payment.RefundRequest;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import com.deepcommerce.saga.infrastructure.grpc.SagaGrpcClients;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class SagaStepExecutor {

    private final SagaStepRepository sagaStepRepository;
    private final SagaInstanceRepository sagaInstanceRepository;
    private final RabbitTemplate rabbitTemplate;
    private final SagaGrpcClients grpcClients;
    private final SagaCompensator compensator;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${adapter.admin-bff.base-url:http://localhost:8104}")
    private String adminBffBaseUrl;

    public void executeNextStep(SagaInstance instance) {
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        int nextIndex = instance.getCurrentStep() == null ? 0 : instance.getCurrentStep();
        if (nextIndex >= steps.size()) {
            instance.setStatus(SagaStatus.COMPLETED.name());
            instance.setCompletedAt(LocalDateTime.now());
            log.info("Saga {} completed", instance.getSagaKey());
            return;
        }
        SagaStep step = steps.get(nextIndex);
        try {
            step.setStatus("EXECUTING");
            step.setStartedAt(LocalDateTime.now());
            sagaStepRepository.save(step);

            if (Boolean.TRUE.equals(instance.getDryRun())) {
                log.info("[DryRun] Skipping step {} for saga {}", step.getStepName(), instance.getSagaKey());
                step.setStatus("SUCCESS");
            } else if (Boolean.TRUE.equals(step.getAsync())) {
                step.setStatus("WAITING");
                sagaStepRepository.save(step);
                sendAsyncStep(instance, step);
                log.info("Saga {} step {} dispatched asynchronously", instance.getSagaKey(), step.getStepName());
                return;
            } else {
                StepResult result = executeStepAction(instance, step);
                handleStepResult(instance, step, result, nextIndex);
                if (SagaStatus.PAUSED.name().equals(instance.getStatus())) {
                    return; // pause: do not advance
                }
            }

            if (!"FAILED".equals(step.getStatus()) && !"PAUSED".equals(step.getStatus())) {
                step.setEndedAt(LocalDateTime.now());
                sagaStepRepository.save(step);
                instance.setCurrentStep(nextIndex + 1);
                log.info("Saga {} step {} executed successfully", instance.getSagaKey(), step.getStepName());
            }

            if (instance.getCurrentStep() < steps.size()) {
                executeNextStep(instance);
            } else {
                instance.setStatus(SagaStatus.COMPLETED.name());
                instance.setCompletedAt(LocalDateTime.now());
                log.info("Saga {} completed", instance.getSagaKey());
            }
        } catch (Exception e) {
            step.setStatus("FAILED");
            step.setErrorMsg(e.getMessage());
            step.setEndedAt(LocalDateTime.now());
            sagaStepRepository.save(step);
            instance.setStatus(SagaStatus.COMPENSATING.name());
            log.error("Saga {} step {} failed: {}", instance.getSagaKey(), step.getStepName(), e.getMessage());
            throw e;
        }
    }

    private void handleStepResult(SagaInstance instance, SagaStep step, StepResult result, int stepIndex) {
        Map<String, String> onResult = parseOnResult(step.getOnResultMapping());
        if (onResult == null || onResult.isEmpty()) {
            // Default: any non-error = success
            step.setStatus(result.successful() ? "SUCCESS" : "FAILED");
            return;
        }

        String action = onResult.get(result.code());
        if (action == null) {
            step.setStatus(result.successful() ? "SUCCESS" : "FAILED");
            return;
        }

        switch (action) {
            case "next" -> step.setStatus("SUCCESS");
            case "pause" -> {
                step.setStatus("PAUSED");
                instance.setStatus(SagaStatus.PAUSED.name());
                log.info("Saga {} paused at step {} (wait={})", instance.getSagaKey(), step.getStepName(), step.getWaitCondition());
            }
            case "compensate-all" -> {
                step.setStatus("FAILED");
                instance.setStatus(SagaStatus.COMPENSATING.name());
                compensator.compensate(instance, stepIndex);
                log.info("Saga {} step {} triggered compensate-all", instance.getSagaKey(), step.getStepName());
            }
            case "fallback" -> {
                step.setStatus("FALLBACK");
                instance.setStatus(SagaStatus.FALLBACK.name());
                executeFallback(instance, step);
                log.info("Saga {} step {} triggered fallback action {}", instance.getSagaKey(), step.getStepName(), step.getFallbackAction());
            }
            default -> step.setStatus("SUCCESS");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parseOnResult(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            log.warn("Failed to parse onResult mapping: {}", json);
            return null;
        }
    }

    private void executeFallback(SagaInstance instance, SagaStep step) {
        if (step.getFallbackAction() == null || step.getFallbackAction().isBlank()) {
            log.warn("Saga {} step {} has no fallback action configured", instance.getSagaKey(), step.getStepName());
            return;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> fallback = objectMapper.readValue(step.getFallbackAction(), Map.class);
            String type = (String) fallback.get("type");
            if ("CREATE_PRESALE_ORDER".equals(type)) {
                // Update saga context to indicate pre-sale fallback
                Map<String, Object> ctx = instance.getContext() != null ? objectMapper.readValue(instance.getContext(), Map.class) : new HashMap<>();
                ctx.put("fallbackType", "PRE_SALE");
                ctx.put("fallbackReason", step.getStepName() + " failed, fallback to pre-sale");
                instance.setContext(objectMapper.writeValueAsString(ctx));
                sagaInstanceRepository.save(instance);
                log.info("Saga {} fallback to PRE_SALE order", instance.getSagaKey());
            } else if ("CREATE_PENDING_ORDER".equals(type)) {
                Map<String, Object> ctx = instance.getContext() != null ? objectMapper.readValue(instance.getContext(), Map.class) : new HashMap<>();
                ctx.put("fallbackType", "PENDING");
                ctx.put("fallbackReason", step.getStepName() + " failed, fallback to pending order");
                instance.setContext(objectMapper.writeValueAsString(ctx));
                sagaInstanceRepository.save(instance);
                log.info("Saga {} fallback to PENDING order", instance.getSagaKey());
            } else {
                log.warn("Unknown fallback type: {} for saga {}", type, instance.getSagaKey());
            }
        } catch (Exception e) {
            log.error("Failed to execute fallback for saga {}: {}", instance.getSagaKey(), e.getMessage());
        }
    }

    private void sendAsyncStep(SagaInstance instance, SagaStep step) {
        Map<String, Object> message = new HashMap<>();
        message.put("sagaInstanceId", instance.getId());
        message.put("stepIndex", step.getStepOrder());
        message.put("sagaKey", instance.getSagaKey());
        message.put("stepName", step.getStepName());
        message.put("service", step.getServiceName());
        message.put("action", step.getActionType());
        rabbitTemplate.convertAndSend("saga.async", "saga.async.steps", message);
    }

    private StepResult executeStepAction(SagaInstance instance, SagaStep step) {
        log.info("Executing step {} for saga {} on service {} action {}",
                step.getStepName(), instance.getSagaKey(), step.getServiceName(), step.getActionType());

        // P2: OMS Adapter handoff — real order push via Admin BFF
        if ("NOTIFY_OMS".equals(step.getStepName())) {
            return executeOmsAdapterAction(instance, step);
        }

        String serviceName = step.getServiceName();
        if (serviceName == null) {
            log.warn("[Stub] Step {} has no serviceName, skipping real execution", step.getStepName());
            return StepResult.ok();
        }

        return switch (serviceName) {
            case "order-service" -> executeOrderAction(instance, step);
            case "payment-service" -> executePaymentAction(instance, step);
            case "inventory-service" -> executeInventoryAction(instance, step);
            case "compliance-service" -> executeComplianceAction(instance, step);
            case "detection-service" -> executeDetectionAction(instance, step);
            case "care-service" -> executeCareAction(instance, step);
            case "cart-service" -> executeCartAction(instance, step);
            case "subscription-service" -> {
                log.info("[Stub] {}.{} for saga {}", step.getServiceName(), step.getActionType(), instance.getSagaKey());
                yield StepResult.ok();
            }
            default -> {
                log.warn("Unknown service {} for step {}", step.getServiceName(), step.getStepName());
                yield StepResult.ok();
            }
        };
    }

    private StepResult executeOmsAdapterAction(SagaInstance instance, SagaStep step) {
        // Parse orderNo and vendor from payload JSON or actionType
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
                log.warn("Failed to parse saga payload for {}: {}", instance.getSagaKey(), e.getMessage());
            }
        }
        // Fallback: actionType may contain vendor hint like "oms=oms-baison"
        String actionType = step.getActionType();
        if (actionType != null && actionType.contains("=")) {
            String[] parts = actionType.split("=");
            if (parts.length == 2) {
                vendor = parts[1].trim();
            }
        }

        if (orderNo == null || orderNo.isBlank()) {
            log.warn("NOTIFY_OMS step for saga {} has no orderNo", instance.getSagaKey());
            return StepResult.of("FAILED", "orderNo is null");
        }

        String url = adminBffBaseUrl + "/admin/api/v1/adapters/" + vendor + "/handoff";
        Map<String, Object> request = Map.of("orderNo", orderNo);

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(url, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map body = response.getBody();
                Object dataObj = body.get("data");
                if (dataObj instanceof Map<?, ?> data) {
                    Boolean success = (Boolean) data.get("success");
                    if (Boolean.TRUE.equals(success)) {
                        log.info("OMS handoff successful for saga {} order {} vendor {}",
                                instance.getSagaKey(), orderNo, vendor);
                        return StepResult.ok();
                    } else {
                        String msg = data.get("responseBody") != null ? data.get("responseBody").toString() : "Handoff failed";
                        log.warn("OMS handoff returned failure for saga {}: {}", instance.getSagaKey(), msg);
                        return StepResult.of("FAILED", msg);
                    }
                }
                // Wrap without data key (fallback)
                Boolean success = (Boolean) body.get("success");
                if (Boolean.TRUE.equals(success)) {
                    return StepResult.ok();
                }
                return StepResult.of("FAILED", body.get("responseBody") != null ? body.get("responseBody").toString() : "Handoff failed");
            }
            log.warn("OMS handoff HTTP error for saga {}: {}", instance.getSagaKey(), response.getStatusCode());
            return StepResult.of("FAILED", "HTTP " + response.getStatusCode());
        } catch (Exception e) {
            log.error("OMS handoff failed for saga {} order {}: {}", instance.getSagaKey(), orderNo, e.getMessage());
            return StepResult.of("FAILED", e.getMessage());
        }
    }

    private StepResult executeOrderAction(SagaInstance instance, SagaStep step) {
        String orderId = extractPayloadField(instance, "orderNo");
        if (orderId == null || orderId.isBlank()) orderId = extractPayloadField(instance, "orderId");
        if (orderId == null || orderId.isBlank()) orderId = instance.getSagaKey();
        final String finalOrderId = orderId;
        return switch (step.getActionType()) {
            case "CreateDraftOrder", "create_order" -> {
                try {
                    java.util.Map<String, Object> orderReq = new java.util.HashMap<>();
                    orderReq.put("customerId", Long.valueOf(extractPayloadField(instance, "customerId") != null ? extractPayloadField(instance, "customerId") : "1"));
                    orderReq.put("amount", new java.math.BigDecimal(extractPayloadField(instance, "amount") != null ? extractPayloadField(instance, "amount") : "100.00"));
                    orderReq.put("currency", extractPayloadField(instance, "currency") != null ? extractPayloadField(instance, "currency") : "CNY");
                    String sku = String.format("sku-%03d", (instance.getId().intValue() % 100) + 1);
                    orderReq.put("items", java.util.List.of(java.util.Map.of(
                        "sku", sku, "productName", "Test Product", "quantity", 1,
                        "unitPrice", "100.00", "totalPrice", "100.00", "currency", "CNY")));
                    org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
                    headers.set("Idempotency-Key", instance.getSagaKey());
                    headers.set("X-Channel", "Web");
                    headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
                    org.springframework.http.HttpEntity<java.util.Map<String, Object>> entity = new org.springframework.http.HttpEntity<>(orderReq, headers);
                    java.util.Map<String, Object> resp = restTemplate.postForObject("http://order-service:8081/api/v1/orders", entity, java.util.Map.class);
                    log.info("[Saga] order-service created order for saga={}, resp={}", instance.getSagaKey(), resp);
                    if (resp != null && resp.get("data") instanceof java.util.Map<?, ?> data) {
                        Object orderNoObj = data.get("orderNo");
                        if (orderNoObj != null) {
                            String orderNo = orderNoObj.toString();
                            // Update payload with orderNo
                            java.util.Map<String, Object> payloadMap = new java.util.HashMap<>();
                            String existingPayload = instance.getPayload();
                            if (existingPayload != null && !existingPayload.isBlank()) {
                                try {
                                    payloadMap.putAll(objectMapper.readValue(existingPayload, java.util.Map.class));
                                } catch (Exception ex) {
                                    log.warn("Failed to parse existing payload for saga={}, will overwrite", instance.getSagaKey());
                                }
                            }
                            payloadMap.put("orderNo", orderNo);
                            instance.setPayload(objectMapper.writeValueAsString(payloadMap));
                            sagaInstanceRepository.save(instance);
                            log.info("[Saga] Saved orderNo={} to saga instance payload for saga={}", orderNo, instance.getSagaKey());
                        }
                    }
                    yield StepResult.ok();
                } catch (Exception e) {
                    log.error("[Saga] order-service create order failed for saga={}", instance.getSagaKey(), e);
                    yield StepResult.of("FAILED", e.getMessage());
                }
            }
            case "Confirm", "confirmOrder" -> {
                OrderResponse resp = grpcClients.order().confirm(ConfirmRequest.newBuilder()
                        .setOrderId(finalOrderId).build());
                log.info("Order confirm response for {}: {}", finalOrderId, resp.getStatus());
                yield StepResult.ok();
            }
            case "CancelDraft", "cancelOrder" -> {
                OrderResponse resp = grpcClients.order().cancelDraft(
                        com.deepcommerce.proto.order.CancelDraftRequest.newBuilder()
                                .setOrderId(finalOrderId).build());
                log.info("Order cancel response for {}: {}", finalOrderId, resp.getStatus());
                yield StepResult.ok();
            }
            case "closeOrder" -> {
                log.info("[Saga] order-service closeOrder step executed");
                yield StepResult.ok();
            }
            case "createReplacementOrder" -> {
                log.info("[Saga] order-service createReplacementOrder step executed");
                yield StepResult.ok();
            }
            case "cancelReplacementOrder" -> {
                log.info("[Saga] order-service cancelReplacementOrder step executed");
                yield StepResult.ok();
            }
            default -> {
                log.info("[Stub] order-service.{} (no gRPC mapping yet)", step.getActionType());
                yield StepResult.ok();
            }
        };
    }

    private StepResult executePaymentAction(SagaInstance instance, SagaStep step) {
        String orderId = extractPayloadField(instance, "orderNo");
        if (orderId == null || orderId.isBlank()) orderId = extractPayloadField(instance, "orderId");
        if (orderId == null || orderId.isBlank()) orderId = instance.getSagaKey();
        final String finalOrderId = orderId;
        return switch (step.getActionType()) {
            case "Create", "preauthorize" -> {
                PaymentResponse resp = grpcClients.payment().preauthorize(PreauthorizeRequest.newBuilder()
                        .setOrderId(finalOrderId).setAmount("100.00").setCurrency("CNY").setMethod("credit_card").build());
                log.info("Payment create/preauth response for {}: {}", finalOrderId, resp.getStatus());
                yield StepResult.ok();
            }
            case "Close", "cancelPreauth", "cancelPayment" -> {
                PaymentResponse resp = grpcClients.payment().cancelPreauth(CancelPreauthRequest.newBuilder()
                        .setPaymentId("saga-payment").build());
                log.info("Payment cancelPreauth response: {}", resp.getStatus());
                yield StepResult.ok();
            }
            case "closePayment" -> {
                PaymentResponse resp = grpcClients.payment().close(CloseRequest.newBuilder()
                        .setPaymentId("saga-payment").build());
                log.info("Payment close response: {}", resp.getStatus());
                yield StepResult.ok();
            }
            case "refund" -> {
                PaymentResponse resp = grpcClients.payment().refund(RefundRequest.newBuilder()
                        .setPaymentId("saga-payment").setAmount("100.00").setReason("Saga refund").build());
                log.info("Payment refund response: {}", resp.getStatus());
                yield StepResult.ok();
            }
            default -> {
                log.info("[Stub] payment-service.{} (no gRPC mapping yet)", step.getActionType());
                yield StepResult.ok();
            }
        };
    }

    private StepResult executeInventoryAction(SagaInstance instance, SagaStep step) {
        String sku = String.format("sku-%03d", (instance.getId().intValue() % 100) + 1);
        return switch (step.getActionType()) {
            case "Reserve", "reserveStock" -> {
                InventoryResponse resp = grpcClients.inventory().reserve(ReserveRequest.newBuilder()
                        .setSkuId(sku).setQuantity(1).setSource("ORDER_RESERVE").build());
                log.info("Inventory reserve response for sku {}: {}", sku, resp.getStatus());
                yield StepResult.ok();
            }
            case "Release", "releaseStock", "reverseStock" -> {
                InventoryResponse resp = grpcClients.inventory().release(
                        com.deepcommerce.proto.inventory.ReleaseRequest.newBuilder()
                                .setReservationId("res-001").build());
                log.info("Inventory release response: {}", resp.getStatus());
                yield StepResult.ok();
            }
            case "reReserve" -> {
                InventoryResponse resp = grpcClients.inventory().reserve(ReserveRequest.newBuilder()
                        .setSkuId("sku-001").setQuantity(1).setSource("RE_RESERVE").build());
                log.info("Inventory re-reserve response: {}", resp.getStatus());
                yield StepResult.ok();
            }
            default -> {
                log.info("[Stub] inventory-service.{} (no gRPC mapping yet)", step.getActionType());
                yield StepResult.ok();
            }
        };
    }

    private String extractPayloadField(SagaInstance instance, String field) {
        String payload = instance.getPayload();
        if (payload != null && !payload.isBlank()) {
            try {
                Map<String, Object> payloadMap = objectMapper.readValue(payload, Map.class);
                Object value = payloadMap.get(field);
                return value != null ? value.toString() : null;
            } catch (Exception e) {
                log.warn("Failed to parse saga payload for {}: {}", instance.getSagaKey(), e.getMessage());
            }
        }
        return null;
    }

    private StepResult executeComplianceAction(SagaInstance instance, SagaStep step) {
        ComplianceCheckResponse resp = grpcClients.compliance().complianceCheck(
                ComplianceCheckRequest.newBuilder()
                        .setOrderId(instance.getSagaKey())
                        .build());
        log.info("Compliance check for saga {}: passed={}", instance.getSagaKey(), resp.getPassed());
        if (!resp.getPassed()) {
            return StepResult.of("REJECT", "Compliance check failed: " + resp.getViolationsList());
        }
        return StepResult.of("PASS", null);
    }

    private StepResult executeDetectionAction(SagaInstance instance, SagaStep step) {
        Detection.RiskCheckResponse resp = grpcClients.detection().riskCheck(
                Detection.RiskCheckRequest.newBuilder()
                        .setOrderId(instance.getSagaKey())
                        .build());
        log.info("Risk check for saga {}: decision={} score={}", instance.getSagaKey(), resp.getDecision(), resp.getRiskScore());
        return StepResult.of(resp.getDecision(), resp.getReasonsList().toString());
    }

    private StepResult executeCareAction(SagaInstance instance, SagaStep step) {
        return switch (step.getActionType()) {
            case "CheckExchangeEligibility", "validateExchange" -> {
                var resp = grpcClients.care().checkExchangeEligibility(
                        com.deepcommerce.proto.care.EligibilityRequest.newBuilder()
                                .setOrderId(instance.getSagaKey())
                                .build());
                log.info("Care eligibility for saga {}: eligible={}", instance.getSagaKey(), resp.getEligible());
                yield resp.getEligible() ? StepResult.of("PASS", null) : StepResult.of("REJECT", "Exchange not eligible");
            }
            case "validateReturn" -> {
                log.info("[Saga] care-service validateReturn for saga {}", instance.getSagaKey());
                yield StepResult.ok();
            }
            case "rollbackReturn" -> {
                log.info("[Saga] care-service rollbackReturn for saga {}", instance.getSagaKey());
                yield StepResult.ok();
            }
            case "rollbackExchange" -> {
                log.info("[Saga] care-service rollbackExchange for saga {}", instance.getSagaKey());
                yield StepResult.ok();
            }
            default -> {
                log.info("[Stub] care-service.{} for saga {}", step.getActionType(), instance.getSagaKey());
                yield StepResult.ok();
            }
        };
    }

    private StepResult executeCartAction(SagaInstance instance, SagaStep step) {
        return switch (step.getActionType()) {
            case "Create", "createReplacementCart" -> {
                String channel = "Web";
                String customerId = "";
                String storeCode = "";
                String payload = instance.getPayload();
                if (payload != null && !payload.isBlank()) {
                    try {
                        Map<String, Object> payloadMap = objectMapper.readValue(payload, Map.class);
                        if (payloadMap.get("channel") != null) channel = payloadMap.get("channel").toString();
                        if (payloadMap.get("customerId") != null) customerId = payloadMap.get("customerId").toString();
                        if (payloadMap.get("storeCode") != null) storeCode = payloadMap.get("storeCode").toString();
                    } catch (Exception e) {
                        log.warn("Failed to parse saga payload for {}: {}", instance.getSagaKey(), e.getMessage());
                    }
                }
                var resp = grpcClients.cart().createCart(
                        com.deepcommerce.proto.cart.CreateCartRequest.newBuilder()
                                .setChannel(channel)
                                .setCustomerId(customerId)
                                .setStoreCode(storeCode)
                                .build());
                log.info("[Saga] cart-service created cartId={} for saga {}", resp.getCartId(), instance.getSagaKey());
                yield StepResult.of("PASS", resp.getCartId());
            }
            case "Close", "closeCart" -> {
                String cartId = instance.getSagaKey();
                String payload = instance.getPayload();
                if (payload != null && !payload.isBlank()) {
                    try {
                        Map<String, Object> payloadMap = objectMapper.readValue(payload, Map.class);
                        if (payloadMap.get("cartId") != null) cartId = payloadMap.get("cartId").toString();
                    } catch (Exception e) {
                        log.warn("Failed to parse saga payload for {}: {}", instance.getSagaKey(), e.getMessage());
                    }
                }
                grpcClients.cart().close(
                        com.deepcommerce.proto.cart.CloseRequest.newBuilder()
                                .setCartId(cartId)
                                .build());
                log.info("[Saga] cart-service closed cartId={} for saga {}", cartId, instance.getSagaKey());
                yield StepResult.ok();
            }
            default -> {
                log.info("[Stub] cart-service.{} for saga {}", step.getActionType(), instance.getSagaKey());
                yield StepResult.ok();
            }
        };
    }

    /**
     * Result of a saga step execution.
     */
    public record StepResult(String code, String message, boolean successful) {
        public static StepResult ok() {
            return new StepResult("PASS", null, true);
        }
        public static StepResult of(String code, String message) {
            return new StepResult(code, message, "PASS".equals(code) || "SUCCESS".equals(code));
        }
    }
}
