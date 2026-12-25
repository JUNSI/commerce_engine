package com.deepcommerce.payment.application.service;

import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.entity.PaymentRefund;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
import com.deepcommerce.payment.domain.repository.PaymentRefundRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment Runtime refund execution and query workflow.
 *
 * <p>Refunds are derived from a succeeded payment intent and executed at the PSP boundary.
 * The controlled simulator is only used when {@code ce.payment.simulator.allowed=true}; no
 * local admin state can mark a refund successful. UNKNOWN/TIMEOUT refunds stay queryable by
 * the original reference and are never retried as a new charge.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRefundService {

    @Data
    public static class RefundRequest {
        private String rmaNo;
        private String orderNo;
        private String paymentNo;
        private BigDecimal amount;
        private String currency;
        private String reason;
        private String provider;
        private String simulateResult;
        private String idempotencyKey;
    }

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_UNKNOWN = "UNKNOWN";

    private final PaymentRefundRepository refundRepository;
    private final PaymentIntentRepository intentRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Value("${ce.payment.refund.enabled:false}")
    private boolean refundEnabled;

    @Value("${ce.payment.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Value("${ce.commerce.url:}")
    private String commerceUrl;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.deepcommerce.payment.application.channel.PspHttpTransport pspTransport;

    @Transactional
    public Map<String, Object> createRefund(RefundRequest request, String headerIdempotencyKey, String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        if (!refundEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment refund workflow is disabled in this environment (ce.payment.refund.enabled=false)");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Refund request is required");
        }
        BigDecimal amount = request.getAmount();
        if (amount == null || amount.signum() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Refund amount must be positive");
        }
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        String rmaNo = trimToNull(request.getRmaNo());
        String orderNo = trimToNull(request.getOrderNo());
        String paymentNo = trimToNull(request.getPaymentNo());
        String currency = upper(request.getCurrency());
        String idempotencyKey = trimToNull(request.getIdempotencyKey());
        if (idempotencyKey == null && headerIdempotencyKey != null && !headerIdempotencyKey.isBlank()) {
            idempotencyKey = headerIdempotencyKey.trim();
        }
        if (idempotencyKey == null && rmaNo != null) {
            idempotencyKey = "rma-refund:" + rmaNo;
        }
        if (orderNo == null && paymentNo == null && rmaNo != null) {
            PaymentRefund existingByRma = refundRepository
                .findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(scope.getTenantId(), rmaNo).orElse(null);
            if (existingByRma != null) {
                orderNo = existingByRma.getOrderNo();
            }
        }
        if (orderNo == null && paymentNo == null && rmaNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Refund must reference orderNo, paymentNo or rmaNo");
        }
        String requestHash = hashRefundRequest(scope.getTenantId(), rmaNo, orderNo, paymentNo, amount, currency, request.getReason());
        if (idempotencyKey != null) {
            PaymentRefund existing = refundRepository
                .findByTenantIdAndIdempotencyKey(scope.getTenantId(), idempotencyKey).orElse(null);
            if (existing != null) {
                if (existing.getRequestHash() != null && !existing.getRequestHash().equals(requestHash)) {
                    throw new DcException(DcErrorCode.CONFLICT,
                        "Idempotency-Key reused with different refund content");
                }
                return toView(existing);
            }
        }
        if (rmaNo != null) {
            PaymentRefund existingByRma = refundRepository
                .findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(scope.getTenantId(), rmaNo).orElse(null);
            if (existingByRma != null) {
                if (existingByRma.getAmount() != null && existingByRma.getAmount().compareTo(amount) == 0
                    && (orderNo == null || Objects.equals(existingByRma.getOrderNo(), orderNo))) {
                    if (idempotencyKey != null && existingByRma.getIdempotencyKey() == null) {
                        existingByRma.setIdempotencyKey(idempotencyKey);
                        existingByRma.setRequestHash(requestHash);
                        refundRepository.save(existingByRma);
                    }
                    return toView(existingByRma);
                }
                throw new DcException(DcErrorCode.CONFLICT,
                    "A different refund already exists for RMA " + rmaNo);
            }
        }
        com.deepcommerce.common.web.security.HighRiskApprovalClient.requireApproved(
            environment, "REFUND", "ORDER", orderNo != null ? orderNo : (rmaNo != null ? rmaNo : paymentNo),
            amount);
        boolean livePsp = pspTransport != null && pspTransport.isLive();
        if (!simulatorAllowed && !livePsp) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment refund simulator is disabled in this environment; signed PSP refund execution is required");
        }

        PaymentIntent intent = resolveSucceededIntent(scope, orderNo, paymentNo);
        if (intent == null) {
            throw new DcException(DcErrorCode.CONFLICT,
                "No succeeded payment intent found for order " + (orderNo != null ? orderNo : paymentNo));
        }
        if (currency != null && !currency.equalsIgnoreCase(intent.getCurrency())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Refund currency does not match payment currency");
        }
        Payment payment = requireLinkedPayment(intent);
        if (!PaymentStatus.SUCCESS.name().equals(payment.getStatus())
            && !PaymentStatus.PARTIAL_REFUNDED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Payment is not refundable in status " + payment.getStatus());
        }
        BigDecimal alreadyRefunded = refundRepository.sumSucceededAmountByIntent(scope.getTenantId(), intent.getIntentNo());
        if (alreadyRefunded == null) alreadyRefunded = BigDecimal.ZERO;
        BigDecimal refundable = payment.getAmount().subtract(alreadyRefunded).setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(refundable) > 0) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Refund amount exceeds refundable amount " + refundable.toPlainString());
        }
        String simulateResult = lower(request.getSimulateResult());
        if (simulateResult == null) simulateResult = "success";
        if (!List.of("success", "declined", "unknown", "timeout").contains(simulateResult)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "simulateResult must be one of success, declined, unknown, timeout");
        }
        String provider = lower(request.getProvider());
        if (provider == null) provider = livePsp ? "psp-http" : "psp-simulator";

        PaymentRefund refund = new PaymentRefund();
        refund.setRefundNo("PREF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT));
        refund.setTenantId(scope.getTenantId());
        refund.setMaisonId(intent.getMaisonId());
        refund.setIntentNo(intent.getIntentNo());
        refund.setPaymentNo(intent.getPaymentNo());
        refund.setPaymentId(intent.getPaymentId());
        refund.setOrderNo(firstNonBlank(orderNo, intent.getOrderNo()));
        refund.setRmaNo(rmaNo);
        refund.setAmount(amount);
        refund.setCurrency(intent.getCurrency());
        refund.setStatus(STATUS_PENDING);
        refund.setReason(trimToNull(request.getReason()));
        refund.setChannel(firstNonBlank(intent.getChannel(), "unknown"));
        refund.setPaymentMethod(intent.getPaymentMethod());
        refund.setProvider(provider);
        refund.setSimulated(!livePsp);
        refund.setIdempotencyKey(idempotencyKey);
        refund.setRequestHash(requestHash);
        refund.setAllowedActions("QUERY_REFUND");
        PaymentRefund saved = refundRepository.save(refund);
        eventPublisher.publishRefundRequested(saved.getPaymentNo(), saved.getRefundNo(), amount, saved.getChannel());

        if (livePsp) {
            Map<String, Object> pspResponse = pspTransport.refund(saved.getRefundNo(), payment, saved.getPaymentNo(),
                amount, saved.getCurrency(), saved.getReason(), idempotencyKey);
            String pspRef = firstNonBlank(text(pspResponse, "providerReference"),
                text(pspResponse, "providerRefundId"), text(pspResponse, "providerRef"));
            if (pspRef != null) saved.setProviderReference(pspRef);
            String pspStatus = upper(text(pspResponse, "status"));
            if ("SUCCESS".equals(pspStatus) || "SUCCEEDED".equals(pspStatus)) {
                applySuccess(saved, intent, payment, pspRef);
            } else if ("FAILED".equals(pspStatus) || "DECLINED".equals(pspStatus)) {
                applyFailure(saved, firstNonBlank(text(pspResponse, "message"),
                    "PSP declined the refund"));
            } else {
                applyUnknown(saved, upper(text(pspResponse, "responseCode")),
                    firstNonBlank(text(pspResponse, "message"),
                        "PSP refund outcome is UNKNOWN — query the original refund reference"));
            }
        } else {
            switch (simulateResult) {
                case "success" -> applySuccess(saved, intent, payment, "PRF-" + randomRef());
                case "declined" -> applyFailure(saved,
                    "Controlled PSP simulator declined the refund");
                case "unknown" -> applyUnknown(saved, "UNKNOWN",
                    "PSP refund response was lost; outcome is UNKNOWN — query the original refund reference");
                default -> applyUnknown(saved, "TIMEOUT",
                    "PSP refund request timed out; outcome is UNKNOWN — query the original refund reference");
            }
        }
        Map<String, Object> view = toView(saved);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("refundNo", saved.getRefundNo());
        details.put("intentNo", saved.getIntentNo());
        details.put("paymentNo", saved.getPaymentNo());
        details.put("orderNo", saved.getOrderNo());
        details.put("rmaNo", saved.getRmaNo());
        if (intent != null && intent.getQuoteNo() != null) details.put("quoteNo", intent.getQuoteNo());
        details.put("amount", saved.getAmount());
        details.put("currency", saved.getCurrency());
        details.put("status", saved.getStatus());
        details.put("simulated", Boolean.TRUE.equals(saved.getSimulated()));
        emitTraceAfterCommit(scope, firstNonBlank(saved.getOrderNo(), saved.getRmaNo(), saved.getPaymentNo()),
            "Payment", "payment-refund", STATUS_SUCCEEDED.equals(saved.getStatus()) ? "success"
                : STATUS_FAILED.equals(saved.getStatus()) ? "failure" : "unknown",
            "Refund " + saved.getStatus() + " for " + saved.getAmount() + " " + saved.getCurrency(),
            details, authorization);
        return view;
    }

    @Transactional
    public Map<String, Object> queryRefund(String refundNo, String simulateQueryResult, String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        if (!refundEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment refund workflow is disabled in this environment (ce.payment.refund.enabled=false)");
        }
        PaymentRefund refund = requireRefund(scope, refundNo);
        if (STATUS_SUCCEEDED.equals(refund.getStatus()) || STATUS_FAILED.equals(refund.getStatus())) {
            return toView(refund);
        }
        boolean liveRefund = !Boolean.TRUE.equals(refund.getSimulated());
        if (!liveRefund && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment refund simulator is disabled in this environment; query the PSP through a signed reconciliation flow");
        }
        PaymentIntent intent = intentRepository
            .findByTenantIdAndIntentNo(scope.getTenantId(), refund.getIntentNo()).orElse(null);
        Payment payment = refund.getPaymentId() != null
            ? paymentRepository.findById(refund.getPaymentId()).orElse(null)
            : paymentRepository.findByPaymentNo(refund.getPaymentNo()).orElse(null);
        if (liveRefund) {
            if (pspTransport == null || !pspTransport.isLive()) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "PSP refund query requires live transport configuration");
            }
            Map<String, Object> pspResponse = pspTransport.queryRefund(
                refund.getRefundNo(), refund.getProviderReference());
            String pspRef = firstNonBlank(text(pspResponse, "providerReference"),
                text(pspResponse, "providerRefundId"), text(pspResponse, "providerRef"));
            if (pspRef != null) refund.setProviderReference(pspRef);
            String pspStatus = upper(text(pspResponse, "status"));
            if ("SUCCESS".equals(pspStatus) || "SUCCEEDED".equals(pspStatus)) {
                applySuccess(refund, intent, payment, refund.getProviderReference());
            } else if ("FAILED".equals(pspStatus) || "DECLINED".equals(pspStatus)) {
                applyFailure(refund, firstNonBlank(text(pspResponse, "message"),
                    "PSP original refund reference resolved as declined"));
            } else {
                applyUnknown(refund, refund.getStatus(),
                    firstNonBlank(text(pspResponse, "message"),
                        "Original PSP refund reference is still UNKNOWN; keep querying, do not create a duplicate refund"));
            }
        } else {
            String queryResult = lower(simulateQueryResult);
            if (queryResult == null) queryResult = "success";
            if (!List.of("success", "declined", "unknown").contains(queryResult)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "queryResult must be one of success, declined, unknown");
            }
            switch (queryResult) {
                case "success" -> applySuccess(refund, intent, payment, refund.getProviderReference());
                case "declined" -> applyFailure(refund, "PSP original refund reference resolved as declined");
                default -> applyUnknown(refund, refund.getStatus(),
                    "Original PSP refund reference is still UNKNOWN; keep querying, do not create a duplicate refund");
            }
        }
        Map<String, Object> refundQueryDetails = new LinkedHashMap<>();
        refundQueryDetails.put("refundNo", refund.getRefundNo());
        if (refund.getIntentNo() != null) refundQueryDetails.put("intentNo", refund.getIntentNo());
        if (refund.getOrderNo() != null) refundQueryDetails.put("orderNo", refund.getOrderNo());
        if (refund.getRmaNo() != null) refundQueryDetails.put("rmaNo", refund.getRmaNo());
        if (refund.getPaymentNo() != null) refundQueryDetails.put("paymentNo", refund.getPaymentNo());
        if (intent != null && intent.getQuoteNo() != null) refundQueryDetails.put("quoteNo", intent.getQuoteNo());
        refundQueryDetails.put("status", refund.getStatus());
        refundQueryDetails.put("simulated", Boolean.TRUE.equals(refund.getSimulated()));
        emitTraceAfterCommit(scope, firstNonBlank(refund.getOrderNo(), refund.getRmaNo(), refund.getPaymentNo()),
            "Payment", "payment-refund-query", STATUS_SUCCEEDED.equals(refund.getStatus()) ? "success"
                : STATUS_FAILED.equals(refund.getStatus()) ? "failure" : "unknown",
            "Refund query resolved status " + refund.getStatus(),
            refundQueryDetails, authorization);
        return toView(refund);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRefund(String refundNo) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        return toView(requireRefund(scope, refundNo));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRefunds(String orderNo, String rmaNo, String intentNo) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        List<PaymentRefund> refunds;
        String normalizedRma = trimToNull(rmaNo);
        if (normalizedRma != null) {
            refunds = refundRepository.findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(scope.getTenantId(), normalizedRma)
                .map(List::of).orElse(List.of());
        } else if (trimToNull(orderNo) != null) {
            refunds = refundRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo.trim());
        } else if (trimToNull(intentNo) != null) {
            refunds = refundRepository.findByTenantIdAndIntentNoOrderByCreatedAtDesc(scope.getTenantId(), intentNo.trim());
        } else {
            refunds = refundRepository.findAll().stream()
                .filter(r -> scope.getTenantId().equals(r.getTenantId()))
                .toList();
        }
        return refunds.stream().map(this::toView).toList();
    }

    private void applySuccess(PaymentRefund refund, PaymentIntent intent, Payment payment, String providerReference) {
        if (STATUS_SUCCEEDED.equals(refund.getStatus())) {
            return;
        }
        refund.setStatus(STATUS_SUCCEEDED);
        refund.setProviderReference(providerReference != null ? providerReference : "PRF-" + randomRef());
        refund.setFailureReason(null);
        refund.setAllowedActions("");
        refundRepository.save(refund);
        if (payment != null) {
            BigDecimal totalRefunded = refundRepository
                .sumSucceededAmountByIntent(refund.getTenantId(), refund.getIntentNo());
            if (totalRefunded == null) totalRefunded = refund.getAmount();
            boolean fullRefund = payment.getAmount() != null && totalRefunded.compareTo(payment.getAmount()) >= 0;
            payment.setStatus(fullRefund ? PaymentStatus.REFUNDED.name() : PaymentStatus.PARTIAL_REFUNDED.name());
            paymentRepository.save(payment);
        }
        eventPublisher.publishPaymentRefunded(refund.getPaymentNo(), refund.getRefundNo(), refund.getAmount());
    }

    private void applyFailure(PaymentRefund refund, String reason) {
        refund.setStatus(STATUS_FAILED);
        refund.setFailureReason(reason);
        refund.setAllowedActions("RETRY_REFUND");
        refundRepository.save(refund);
    }

    private void applyUnknown(PaymentRefund refund, String attemptStatus, String message) {
        refund.setStatus(STATUS_UNKNOWN);
        refund.setFailureReason(message);
        refund.setAllowedActions("QUERY_REFUND");
        if (refund.getProviderReference() == null) {
            refund.setProviderReference("PRF-" + randomRef());
        }
        refundRepository.save(refund);
    }

    private PaymentIntent resolveSucceededIntent(TransactionScope scope, String orderNo, String paymentNo) {
        if (orderNo != null) {
            List<PaymentIntent> intents = intentRepository
                .findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo);
            return intents.stream()
                .filter(i -> STATUS_SUCCEEDED.equalsIgnoreCase(i.getStatus()))
                .filter(i -> paymentNo == null || paymentNo.equals(i.getPaymentNo()))
                .findFirst().orElse(null);
        }
        if (paymentNo != null) {
            PaymentIntent byPaymentNo = intentRepository
                .findFirstByTenantIdAndPaymentNoOrderByCreatedAtDesc(scope.getTenantId(), paymentNo).orElse(null);
            if (byPaymentNo != null) {
                return STATUS_SUCCEEDED.equalsIgnoreCase(byPaymentNo.getStatus()) ? byPaymentNo : null;
            }
            List<PaymentIntent> all = intentRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId());
            return all.stream()
                .filter(i -> STATUS_SUCCEEDED.equalsIgnoreCase(i.getStatus()))
                .filter(i -> paymentNo.equals(i.getPaymentNo()))
                .findFirst().orElse(null);
        }
        return null;
    }

    private Payment requireLinkedPayment(PaymentIntent intent) {
        Payment payment = intent.getPaymentId() != null
            ? paymentRepository.findById(intent.getPaymentId())
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND, "Linked payment not found"))
            : paymentRepository.findByPaymentNo(intent.getPaymentNo())
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND, "Linked payment not found"));
        if (payment.getTenantId() != null && intent.getTenantId() != null
            && !payment.getTenantId().equals(intent.getTenantId())) {
            throw new DcException(DcErrorCode.PAYMENT_NOT_FOUND, "Linked payment not found");
        }
        return payment;
    }

    private PaymentRefund requireRefund(TransactionScope scope, String refundNo) {
        if (refundNo == null || refundNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "refundNo is required");
        }
        return refundRepository.findByTenantIdAndRefundNo(scope.getTenantId(), refundNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Payment refund not found: " + refundNo));
    }

    private void requireNonGroupTenant(TransactionScope scope) {
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial payment refunds");
        }
    }

    public Map<String, Object> toView(PaymentRefund refund) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", refund.getId());
        view.put("refundNo", refund.getRefundNo());
        view.put("tenantId", refund.getTenantId());
        view.put("intentNo", refund.getIntentNo());
        view.put("paymentNo", refund.getPaymentNo());
        view.put("orderNo", refund.getOrderNo());
        view.put("rmaNo", refund.getRmaNo());
        view.put("amount", refund.getAmount());
        view.put("currency", refund.getCurrency());
        view.put("status", refund.getStatus());
        view.put("reason", refund.getReason());
        view.put("channel", refund.getChannel());
        view.put("paymentMethod", refund.getPaymentMethod());
        view.put("provider", refund.getProvider());
        view.put("providerReference", refund.getProviderReference());
        view.put("simulated", Boolean.TRUE.equals(refund.getSimulated()));
        view.put("failureReason", refund.getFailureReason());
        view.put("allowedActions", splitActions(refund.getAllowedActions()));
        view.put("createdAt", refund.getCreatedAt());
        view.put("updatedAt", refund.getUpdatedAt());
        return view;
    }

    private String hashRefundRequest(String tenantId, String rmaNo, String orderNo, String paymentNo,
                                     BigDecimal amount, String currency, String reason) {
        String canonical = String.join("|",
            tenantId == null ? "" : tenantId,
            rmaNo == null ? "" : rmaNo,
            orderNo == null ? "" : orderNo,
            paymentNo == null ? "" : paymentNo,
            amount.toPlainString(),
            currency == null ? "" : currency,
            reason == null ? "" : reason);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private void emitTraceAfterCommit(TransactionScope scope, String reference, String stage, String stageKey,
                                      String status, String message, Map<String, Object> details,
                                      String authorization) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emitTrace(scope, reference, stage, stageKey, status, message, details, authorization);
                }
            });
        } else {
            emitTrace(scope, reference, stage, stageKey, status, message, details, authorization);
        }
    }

    private void emitTrace(TransactionScope scope, String reference, String stage, String stageKey,
                           String status, String message, Map<String, Object> details, String authorization) {
        if (commerceUrl == null || commerceUrl.isBlank()) {
            return;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("reference", reference == null ? "unknown" : reference);
            body.put("source", "payment-runtime");
            body.put("stage", stage);
            body.put("stageKey", stageKey);
            body.put("status", status);
            body.put("message", message);
            body.put("details", details);
            String base = commerceUrl.replaceAll("/+$", "");
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (authorization != null && !authorization.isBlank()) headers.put("Authorization", authorization);
            InternalHttpClient.postJson(base + "/api/v1/traces/events",
                objectMapper.writeValueAsString(body), headers, Duration.ofSeconds(2));
        } catch (Exception e) {
            log.debug("Refund trace emission to commerce runtime skipped: {}", e.getMessage());
        }
    }

    private static String randomRef() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }

    private static List<String> splitActions(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> actions = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) actions.add(part.trim());
        }
        return actions;
    }

    private static String upper(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String lower(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String text(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) return null;
        String value = String.valueOf(map.get(key)).trim();
        return value.isEmpty() ? null : value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
