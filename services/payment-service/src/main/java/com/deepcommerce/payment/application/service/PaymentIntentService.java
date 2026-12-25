package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentAttempt;
import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.entity.PaymentRefund;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.repository.PaymentAttemptRepository;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
import com.deepcommerce.payment.domain.repository.PaymentRefundRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.common.web.client.InternalHttpClient;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Payment intent + attempt ledger + controlled PSP simulator.
 *
 * <p>Payment intents must be bound to a trusted Quote (verified against commerce runtime when
 * enabled) or to an accepted Order reference. The client never invents an amount without a
 * quote/order binding, and merchant routing is decided server-side from configuration.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentIntentService {

    @Data
    public static class IntentRequest {
        private String quoteNo;
        private String orderNo;
        private BigDecimal amount;
        private String currency;
        private String merchantId;
        private String sellingEntityId;
        private String channel;
        private String paymentMethod;
        private String policyReleaseId;
        private String policyVersion;
        private String idempotencyKey;
    }

    @Data
    public static class AttemptRequest {
        private String provider;
        private String simulateResult;
        private String queryResult;
        private String idempotencyKey;
    }

    private static final String STATUS_CREATED = "CREATED";
    private static final String STATUS_PROCESSING = "PROCESSING";
    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_UNKNOWN = "UNKNOWN";

    private static final String REFUND_DEFERRED_REASON =
        "Refund workflow is deferred to M phase (P0-23); only recorded payment facts are exposed.";

    private final PaymentIntentRepository intentRepository;
    private final PaymentAttemptRepository attemptRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.payment.simulator.allowed:false}")
    private boolean simulatorAllowed;

    @Value("${ce.payment.intent.verify-quote:true}")
    private boolean verifyQuote;

    @Value("${ce.payment.merchant.default-id:MERCH-CN-DEFAULT}")
    private String defaultMerchantId;

    @Value("${ce.payment.merchant.routes:}")
    private String merchantRoutes;

    @Value("${ce.commerce.url:}")
    private String commerceUrl;

    @Autowired(required = false)
    private PaymentPolicyService paymentPolicyService;

    @Autowired(required = false)
    private PaymentRefundRepository paymentRefundRepository;

    @Value("${ce.payment.refund.enabled:false}")
    private boolean refundEnabled;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    private com.deepcommerce.payment.application.channel.PspHttpTransport pspTransport;

    private <T> T inTransaction(java.util.function.Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        return new TransactionTemplate(transactionManager).execute(status -> action.get());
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

    public Map<String, Object> createIntent(IntentRequest request, String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot create commercial payment intents");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Payment intent request is required");
        }
        String quoteNo = trimToNull(request.getQuoteNo());
        String orderNo = trimToNull(request.getOrderNo());
        if (quoteNo == null && orderNo == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "Payment intent must be bound to a quoteNo or orderNo");
        }
        String currency = upper(request.getCurrency());
        if (currency != null && !currency.matches("[A-Z]{3}")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency must be a 3-letter ISO code");
        }
        BigDecimal amount = request.getAmount();
        String channel = upper(firstNonBlank(request.getChannel(), "WEB"));
        String paymentMethod = upper(firstNonBlank(request.getPaymentMethod(), "ALIPAY"));
        String policyReleaseId = trimToNull(request.getPolicyReleaseId());
        String policyVersion = trimToNull(request.getPolicyVersion());

        JsonNode verifiedQuote = null;
        if (quoteNo != null) {
            verifiedQuote = verifyQuote(scope, quoteNo, authorization);
            if (verifiedQuote != null) {
                String quoteStatus = text(verifiedQuote, "status");
                boolean consumedForBoundOrder = "CONSUMED".equalsIgnoreCase(quoteStatus) && orderNo != null;
                if (!"ACTIVE".equalsIgnoreCase(quoteStatus) && !consumedForBoundOrder) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Quote is not active: " + quoteStatus + " (" + quoteNo + ")");
                }
                String expiresAt = text(verifiedQuote, "expiresAt");
                if (expiresAt != null && !consumedForBoundOrder) {
                    try {
                        LocalDateTime expiry = OffsetDateTime.parse(expiresAt).toLocalDateTime();
                        if (LocalDateTime.now().isAfter(expiry)) {
                            throw new DcException(DcErrorCode.INVALID_REQUEST,
                                "Quote has expired; request a new quote before paying");
                        }
                    } catch (DcException e) {
                        throw e;
                    } catch (Exception ignored) {
                        // non ISO timestamps are validated by commerce runtime on order creation
                    }
                }
                BigDecimal quoteTotal = verifiedQuote.hasNonNull("totalAmount")
                    ? verifiedQuote.path("totalAmount").decimalValue() : null;
                if (quoteTotal != null) {
                    if (amount == null) {
                        amount = quoteTotal;
                    } else if (amount.setScale(2, RoundingMode.HALF_UP)
                            .compareTo(quoteTotal.setScale(2, RoundingMode.HALF_UP)) != 0) {
                        throw new DcException(DcErrorCode.INVALID_REQUEST,
                            "Payment intent amount does not match quote total");
                    }
                }
                String quoteCurrency = upper(text(verifiedQuote, "currency"));
                if (quoteCurrency != null) {
                    if (currency == null) {
                        currency = quoteCurrency;
                    } else if (!currency.equals(quoteCurrency)) {
                        throw new DcException(DcErrorCode.INVALID_REQUEST,
                            "Payment intent currency does not match quote currency");
                    }
                }
                if (policyReleaseId == null) policyReleaseId = text(verifiedQuote, "policyReleaseId");
                if (policyVersion == null) policyVersion = text(verifiedQuote, "policyVersion");
            }
        }
        String cartNo = null;
        String checkoutCartNo = null;
        if (quoteNo != null && verifiedQuote != null) {
            cartNo = text(verifiedQuote, "cartId");
            checkoutCartNo = text(verifiedQuote, "checkoutCartId");
        }
        JsonNode verifiedOrder = null;
        if (orderNo != null && verifyQuote) {
            verifiedOrder = verifyOrder(scope, orderNo, quoteNo, verifiedQuote, authorization);
            String orderStatus = text(verifiedOrder, "status");
            if (orderStatus == null || List.of("REJECTED", "PENDING_REVIEW", "RISK_UNAVAILABLE", "CANCELLED",
                "RETURNED", "COMPLETED").contains(orderStatus.toUpperCase(Locale.ROOT))) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "Order is not payable in status " + orderStatus + " (" + orderNo + ")");
            }
            String risk = text(verifiedOrder, "riskDecision");
            if (risk != null && !risk.isBlank() && !"PASS".equalsIgnoreCase(risk)) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Order risk decision is not PASS: " + risk);
            }
            BigDecimal orderTotal = verifiedOrder.hasNonNull("totalAmount")
                ? verifiedOrder.path("totalAmount").decimalValue() : null;
            if (orderTotal != null) {
                if (amount == null) {
                    amount = orderTotal;
                } else if (amount.setScale(2, RoundingMode.HALF_UP)
                        .compareTo(orderTotal.setScale(2, RoundingMode.HALF_UP)) != 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Payment intent amount does not match order total");
                }
            }
            String orderCurrency = upper(text(verifiedOrder, "currency"));
            if (orderCurrency != null) {
                if (currency == null) currency = orderCurrency;
                else if (!currency.equals(orderCurrency)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Payment intent currency does not match order currency");
                }
            }
            if (quoteNo != null) {
                String orderQuote = text(verifiedOrder, "quoteNo");
                if (orderQuote != null && !orderQuote.equals(quoteNo)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Order is bound to a different quote");
                }
                String orderCart = text(verifiedOrder, "cartId");
                String orderCheckout = text(verifiedOrder, "checkoutCartId");
                if (cartNo != null && orderCart != null && !cartNo.equals(orderCart)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST, "Order basket does not match quote basket");
                }
                if (checkoutCartNo != null && orderCheckout != null && !checkoutCartNo.equals(orderCheckout)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Order checkout basket does not match quote checkout basket");
                }
                if (cartNo == null) cartNo = orderCart;
                if (checkoutCartNo == null) checkoutCartNo = orderCheckout;
            }
            if (policyReleaseId == null) policyReleaseId = text(verifiedOrder, "policyReleaseId");
            if (policyVersion == null) policyVersion = text(verifiedOrder, "policyVersion");
            if (orderNo != null && policyReleaseId == null) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Order has no trusted policy snapshot; refusing payment intent");
            }
        }
        if (amount == null || amount.signum() <= 0) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Payment intent amount must be positive");
        }
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        if (currency == null || !currency.matches("[A-Z]{3}")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Currency is required when quote is not provided");
        }
        LocalDateTime policyExpiresAt = null;
        LocalDateTime policyVerifiedAt = null;
        String policySource = null;
        if (verifyQuote && paymentPolicyService != null) {
            TransactionScope policyScope = TransactionScope.builder()
                .tenantId(scope.getTenantId())
                .maisonId(scope.getMaisonId())
                .marketId(scope.getMarketId() != null ? scope.getMarketId() : "cn")
                .sellingEntityId(scope.getSellingEntityId() != null ? scope.getSellingEntityId()
                    : trimToNull(request.getSellingEntityId()))
                .build();
            PaymentPolicyService.Snapshot snapshot = paymentPolicyService.verifyForPayment(
                policyScope, policyReleaseId, policyVersion, channel, paymentMethod, amount, currency, authorization);
            policyReleaseId = snapshot.releaseNo();
            policyVersion = snapshot.contentHash();
            policyExpiresAt = snapshot.expiresAt();
            policyVerifiedAt = snapshot.verifiedAt();
            policySource = snapshot.source();
        }
        String resolvedMerchant = resolveMerchant(scope, channel, paymentMethod);
        String requestedMerchant = trimToNull(request.getMerchantId());
        if (requestedMerchant != null && !requestedMerchant.equals(resolvedMerchant)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Merchant does not match configured routing for " + paymentMethod);
        }
        String idempotencyKey = trimToNull(request.getIdempotencyKey());
        String requestHash = hashIntentRequest(quoteNo, orderNo, amount, currency, resolvedMerchant,
            channel, paymentMethod, scope.getTenantId());
        if (idempotencyKey != null) {
            var existing = intentRepository.findByTenantIdAndIdempotencyKey(scope.getTenantId(), idempotencyKey);
            if (existing.isPresent()) {
                if (existing.get().getRequestHash() != null
                    && !existing.get().getRequestHash().equals(requestHash)) {
                    throw new DcException(DcErrorCode.CONFLICT,
                        "Idempotency-Key reused with different payment intent content");
                }
                return toView(existing.get());
            }
        }

        final BigDecimal finalAmount = amount;
        final String finalCurrency = currency;
        final String finalPolicyReleaseId = policyReleaseId;
        final String finalPolicyVersion = policyVersion;
        final LocalDateTime finalPolicyExpiresAt = policyExpiresAt;
        final LocalDateTime finalPolicyVerifiedAt = policyVerifiedAt;
        final String finalPolicySource = policySource;
        final String finalCartNo = cartNo;
        final String finalCheckoutCartNo = checkoutCartNo;
        final String sellingEntityId = trimToNull(request.getSellingEntityId());
        String intentNo = "PINT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();
        String paymentNo = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();

        Map<String, Object> view = inTransaction(() -> {
            Payment payment = new Payment();
            payment.setTenantId(scope.getTenantId());
            payment.setPaymentNo(paymentNo);
            payment.setOrderNo(orderNo);
            payment.setAmount(finalAmount);
            payment.setCurrency(finalCurrency);
            payment.setPaymentMethod(paymentMethod);
            payment.setChannel(channel);
            payment.setStatus(PaymentStatus.CREATED.name());
            payment.setExpiredAt(LocalDateTime.now().plusHours(24));
            payment.setIdempotencyKey("intent:" + intentNo);
            payment.setMetadata("{\"intentNo\":\"" + intentNo + "\",\"quoteNo\":\"" + (quoteNo == null ? "" : quoteNo)
                + "\",\"merchantId\":\"" + resolvedMerchant + "\"}");
            Payment savedPayment = paymentRepository.save(payment);

            PaymentIntent intent = new PaymentIntent();
            intent.setIntentNo(intentNo);
            intent.setTenantId(scope.getTenantId());
            intent.setMaisonId(scope.getMaisonId() == null ? scope.getTenantId() : scope.getMaisonId());
            intent.setQuoteNo(quoteNo);
            intent.setOrderNo(orderNo);
            intent.setAmount(finalAmount);
            intent.setCurrency(finalCurrency);
            intent.setMerchantId(resolvedMerchant);
            intent.setSellingEntityId(sellingEntityId);
            intent.setChannel(channel);
            intent.setPaymentMethod(paymentMethod);
            intent.setStatus(STATUS_CREATED);
            intent.setPaymentNo(savedPayment.getPaymentNo());
            intent.setPaymentId(savedPayment.getId());
            intent.setPolicyReleaseId(finalPolicyReleaseId);
            intent.setPolicyVersion(finalPolicyVersion);
            intent.setPolicyExpiresAt(finalPolicyExpiresAt);
            intent.setPolicyVerifiedAt(finalPolicyVerifiedAt);
            intent.setPolicySource(finalPolicySource);
            intent.setCartNo(finalCartNo);
            intent.setCheckoutCartNo(finalCheckoutCartNo);
            intent.setIdempotencyKey(idempotencyKey);
            intent.setRequestHash(requestHash);
            intent.setAllowedActions("START_ATTEMPT");
            PaymentIntent saved = intentRepository.save(intent);
            eventPublisher.publishPaymentCreated(savedPayment.getPaymentNo(), orderNo, finalAmount, finalCurrency);
            return toView(saved);
        });

        Map<String, Object> traceDetails = new LinkedHashMap<>();
        traceDetails.put("intentNo", intentNo);
        traceDetails.put("paymentNo", paymentNo);
        traceDetails.put("amount", finalAmount);
        traceDetails.put("currency", finalCurrency);
        traceDetails.put("merchantId", resolvedMerchant);
        traceDetails.put("quoteNo", quoteNo == null ? "" : quoteNo);
        traceDetails.put("orderNo", orderNo == null ? "" : orderNo);
        traceDetails.put("policyReleaseId", finalPolicyReleaseId == null ? "" : finalPolicyReleaseId);
        traceDetails.put("policyVersion", finalPolicyVersion == null ? "" : finalPolicyVersion);
        traceDetails.put("policySource", finalPolicySource == null ? "" : finalPolicySource);
        emitTrace(scope, firstNonBlank(orderNo, quoteNo, intentNo), "Payment", "payment-intent", "success",
            "Payment intent created and bound to " + (quoteNo != null ? "quote " + quoteNo : "order " + orderNo),
            traceDetails, authorization);
        return view;
    }

    @Transactional
    public Map<String, Object> createAttempt(String intentNo, AttemptRequest request, String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        PaymentIntent intent = requireIntent(scope, intentNo);
        boolean livePsp = pspTransport != null && pspTransport.isLive();
        if (!simulatorAllowed && !livePsp) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment simulator is disabled in this environment; use signed PSP callbacks");
        }
        if (request == null) request = new AttemptRequest();
        String idempotencyKey = trimToNull(request.getIdempotencyKey());
        if (idempotencyKey != null) {
            var existingAttempt = attemptRepository
                .findByTenantIdAndIntentNoAndIdempotencyKey(scope.getTenantId(), intentNo, idempotencyKey);
            if (existingAttempt.isPresent()) {
                return toView(intent);
            }
        }
        if (STATUS_SUCCEEDED.equals(intent.getStatus())) {
            throw new DcException(DcErrorCode.CONFLICT, "Payment intent already succeeded; do not repeat the charge");
        }
        if (STATUS_UNKNOWN.equals(intent.getStatus()) || STATUS_PROCESSING.equals(intent.getStatus())) {
            throw new DcException(DcErrorCode.CONFLICT,
                "Payment outcome is not final; query the original attempt before retrying");
        }
        String provider = livePsp
            ? lower(firstNonBlank(request.getProvider(), intent.getPaymentMethod(), "psp-http"))
            : lower(firstNonBlank(request.getProvider(), "psp-simulator"));
        String simulateResult = lower(firstNonBlank(request.getSimulateResult(), "success"));
        if (!List.of("success", "declined", "unknown", "timeout").contains(simulateResult)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "simulateResult must be one of success, declined, unknown, timeout");
        }
        String queryResult = lower(request.getQueryResult());
        if (queryResult != null && !List.of("success", "declined", "unknown").contains(queryResult)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST,
                "queryResult must be one of success, declined, unknown");
        }

        String attemptNo = "PATT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();
        String providerReference = "PSP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        PaymentAttempt attempt = new PaymentAttempt();
        attempt.setAttemptNo(attemptNo);
        attempt.setIntentNo(intentNo);
        attempt.setTenantId(scope.getTenantId());
        attempt.setProvider(provider);
        attempt.setStatus("PENDING");
        attempt.setProviderReference(providerReference);
        attempt.setIdempotencyKey(idempotencyKey);
        attempt.setSimulated(!livePsp);
        attempt.setSimulateResult(simulateResult);
        attempt.setQueryResult(queryResult);
        attemptRepository.save(attempt);

        Payment payment = requireLinkedPayment(intent);
        if (!PaymentStatus.SUCCESS.name().equals(payment.getStatus())) {
            payment.setStatus(PaymentStatus.PAYING.name());
            if (payment.getChannel() == null) payment.setChannel(intent.getChannel());
            if (payment.getPaymentMethod() == null) payment.setPaymentMethod(intent.getPaymentMethod());
            paymentRepository.save(payment);
        }
        intent.setStatus(STATUS_PROCESSING);
        intent.setAllowedActions("QUERY_ORIGINAL_REFERENCE");
        intentRepository.save(intent);

        if (livePsp) {
            Map<String, Object> pspResponse = pspTransport.attempt(attemptNo, intent, idempotencyKey);
            String pspRef = text(pspResponse, "providerReference");
            if (pspRef == null) pspRef = text(pspResponse, "providerRef");
            if (pspRef != null && !pspRef.isBlank()) {
                providerReference = pspRef;
                attempt.setProviderReference(pspRef);
            }
            String pspStatus = upper(text(pspResponse, "status"));
            if ("SUCCESS".equals(pspStatus) || "SUCCEEDED".equals(pspStatus)) {
                boolean newlyPaid = applySuccess(intent, attempt, payment, providerReference);
                if (newlyPaid) notifyOrderPaymentSucceededAfterCommit(intent, scope, authorization);
            } else if ("DECLINED".equals(pspStatus) || "FAILED".equals(pspStatus)) {
                applyFailure(intent, attempt, payment, "DECLINED",
                    firstNonBlank(text(pspResponse, "message"), "Payment was declined by PSP"));
            } else {
                String code = upper(text(pspResponse, "responseCode"));
                applyUnknown(intent, attempt, "TIMEOUT".equals(code) ? "TIMEOUT" : "UNKNOWN",
                    firstNonBlank(text(pspResponse, "message"),
                        "PSP outcome is UNKNOWN — query the original reference, do not repeat the charge"));
            }
        } else {
            switch (simulateResult) {
                case "success" -> {
                    boolean newlyPaid = applySuccess(intent, attempt, payment, providerReference);
                    if (newlyPaid) notifyOrderPaymentSucceededAfterCommit(intent, scope, authorization);
                }
                case "declined" -> applyFailure(intent, attempt, payment, "DECLINED",
                    "Payment was declined by the controlled PSP simulator");
                case "unknown" -> applyUnknown(intent, attempt, "UNKNOWN",
                    "PSP response was lost; outcome is UNKNOWN — query the original reference, do not repeat the charge");
                default -> applyUnknown(intent, attempt, "TIMEOUT",
                    "PSP request timed out; outcome is UNKNOWN — query the original reference");
            }
        }
        Map<String, Object> attemptTraceDetails = new LinkedHashMap<>();
        attemptTraceDetails.put("intentNo", intentNo);
        attemptTraceDetails.put("attemptNo", attemptNo);
        attemptTraceDetails.put("provider", provider);
        attemptTraceDetails.put("providerReference", providerReference);
        attemptTraceDetails.put("simulated", Boolean.TRUE.equals(attempt.getSimulated()));
        attemptTraceDetails.put("paymentNo", intent.getPaymentNo());
        if (intent.getOrderNo() != null) attemptTraceDetails.put("orderNo", intent.getOrderNo());
        if (intent.getQuoteNo() != null) attemptTraceDetails.put("quoteNo", intent.getQuoteNo());
        emitTraceAfterCommit(scope, firstNonBlank(intent.getOrderNo(), intent.getQuoteNo(), intentNo), "Payment",
            "payment-attempt", "SUCCESS".equals(attempt.getStatus()) ? "success"
                : "FAILED".equals(attempt.getStatus()) ? "failure" : "unknown",
            attempt.getResponseMessage(), attemptTraceDetails, authorization);
        return toView(intent);
    }

    @Transactional
    public Map<String, Object> queryAttempt(String intentNo, String attemptNo, String simulateQueryResult,
                                           String authorization) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        PaymentIntent intent = requireIntent(scope, intentNo);
        PaymentAttempt attempt;
        if (attemptNo == null || attemptNo.isBlank() || "original".equalsIgnoreCase(attemptNo)) {
            attempt = attemptRepository.findFirstByTenantIdAndIntentNoOrderByCreatedAtDesc(scope.getTenantId(), intentNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "No attempt found for intent: " + intentNo));
        } else {
            attempt = attemptRepository.findByTenantIdAndIntentNoAndAttemptNo(
                    scope.getTenantId(), intentNo, attemptNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Payment attempt not found: " + attemptNo));
        }
        if (List.of("SUCCESS", "FAILED").contains(attempt.getStatus())) {
            return toView(intent);
        }
        boolean liveAttempt = pspTransport != null && pspTransport.isLive()
            && !Boolean.TRUE.equals(attempt.getSimulated());
        if (!liveAttempt && !simulatorAllowed) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Payment simulator is disabled in this environment; query the PSP through a signed reconciliation flow");
        }
        Payment payment = requireLinkedPayment(intent);
        if (liveAttempt) {
            Map<String, Object> pspResponse = pspTransport.query(attempt.getProviderReference());
            String pspRef = firstNonBlank(text(pspResponse, "providerReference"),
                text(pspResponse, "providerRef"), attempt.getProviderReference());
            if (pspRef != null) attempt.setProviderReference(pspRef);
            String pspStatus = upper(text(pspResponse, "status"));
            if ("SUCCESS".equals(pspStatus) || "SUCCEEDED".equals(pspStatus)) {
                boolean newlyPaid = applySuccess(intent, attempt, payment, attempt.getProviderReference());
                if (newlyPaid) notifyOrderPaymentSucceededAfterCommit(intent, scope, authorization);
            } else if ("DECLINED".equals(pspStatus) || "FAILED".equals(pspStatus)) {
                applyFailure(intent, attempt, payment, "DECLINED_AFTER_QUERY",
                    firstNonBlank(text(pspResponse, "message"), "Original PSP reference resolved as declined"));
            } else {
                applyUnknown(intent, attempt, attempt.getStatus(),
                    firstNonBlank(text(pspResponse, "message"),
                        "Original PSP reference is still UNKNOWN; keep querying, do not repeat the charge"));
            }
        } else {
            String queryResult = lower(firstNonBlank(simulateQueryResult, attempt.getQueryResult(), "success"));
            if (!List.of("success", "declined", "unknown").contains(queryResult)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST,
                    "queryResult must be one of success, declined, unknown");
            }
            switch (queryResult) {
                case "success" -> {
                    boolean newlyPaid = applySuccess(intent, attempt, payment, attempt.getProviderReference());
                    if (newlyPaid) notifyOrderPaymentSucceededAfterCommit(intent, scope, authorization);
                }
                case "declined" -> applyFailure(intent, attempt, payment, "DECLINED_AFTER_QUERY",
                    "Original PSP reference resolved as declined");
                default -> applyUnknown(intent, attempt, attempt.getStatus(),
                    "Original PSP reference is still UNKNOWN; keep querying, do not repeat the charge");
            }
        }
        Map<String, Object> queryTraceDetails = new LinkedHashMap<>();
        queryTraceDetails.put("intentNo", intentNo);
        queryTraceDetails.put("attemptNo", attempt.getAttemptNo());
        queryTraceDetails.put("providerReference", attempt.getProviderReference());
        queryTraceDetails.put("resolvedStatus", attempt.getStatus());
        queryTraceDetails.put("simulated", Boolean.TRUE.equals(attempt.getSimulated()));
        queryTraceDetails.put("paymentNo", intent.getPaymentNo());
        if (intent.getOrderNo() != null) queryTraceDetails.put("orderNo", intent.getOrderNo());
        if (intent.getQuoteNo() != null) queryTraceDetails.put("quoteNo", intent.getQuoteNo());
        emitTraceAfterCommit(scope, firstNonBlank(intent.getOrderNo(), intent.getQuoteNo(), intentNo), "Payment",
            "payment-query", "SUCCESS".equals(attempt.getStatus()) ? "success"
                : "FAILED".equals(attempt.getStatus()) ? "failure" : "unknown",
            attempt.getResponseMessage(), queryTraceDetails, authorization);
        return toView(intent);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getIntent(String intentNo) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        return toView(requireIntent(scope, intentNo));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listIntents(String quoteNo, String orderNo) {
        return listIntents(quoteNo, orderNo, null, null);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listIntents(String quoteNo, String orderNo, String status, String search) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        String normalizedQuote = trimToNull(quoteNo);
        String normalizedOrder = trimToNull(orderNo);
        String normalizedStatus = upper(status);
        String normalizedSearch = trimToNull(search);
        List<PaymentIntent> intents;
        if (normalizedStatus != null || normalizedSearch != null) {
            intents = intentRepository.searchIntents(scope.getTenantId(), normalizedQuote, normalizedOrder,
                normalizedStatus, normalizedSearch == null ? null : "%" + normalizedSearch.toLowerCase(Locale.ROOT) + "%");
        } else if (normalizedQuote != null) {
            intents = intentRepository.findByTenantIdAndQuoteNoOrderByCreatedAtDesc(scope.getTenantId(), normalizedQuote);
        } else if (normalizedOrder != null) {
            intents = intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), normalizedOrder);
        } else {
            intents = intentRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId());
        }
        return intents.stream().map(this::toView).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageIntents(String quoteNo, String orderNo, String status, String search,
                                           int page, int size) {
        List<Map<String, Object>> all = listIntents(quoteNo, orderNo, status, search);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int from = safePage * safeSize;
        int to = Math.min(from + safeSize, all.size());
        List<Map<String, Object>> content = from < all.size() ? all.subList(from, to) : List.of();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("total", all.size());
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("hasNext", (long) to < all.size());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summaryIntents() {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        List<Object[]> rows = intentRepository.aggregateByStatus(scope.getTenantId());
        Map<String, Long> counts = new LinkedHashMap<>();
        BigDecimal succeededAmount = BigDecimal.ZERO;
        long total = 0L;
        for (Object[] row : rows) {
            String status = row[0] == null ? "UNKNOWN" : String.valueOf(row[0]).toUpperCase(Locale.ROOT);
            long count = row[1] instanceof Number n ? n.longValue() : 0L;
            counts.put(status, count);
            total += count;
            if ("SUCCEEDED".equals(status) && row[2] instanceof BigDecimal amount) {
                succeededAmount = succeededAmount.add(amount);
            } else if ("SUCCEEDED".equals(status) && row[2] != null) {
                succeededAmount = succeededAmount.add(new BigDecimal(String.valueOf(row[2])));
            }
        }
        long created = counts.getOrDefault("CREATED", 0L);
        long processing = created + counts.getOrDefault("PROCESSING", 0L);
        long failed = counts.getOrDefault("FAILED", 0L) + counts.getOrDefault("CLOSED", 0L);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", total);
        summary.put("created", created);
        summary.put("processing", processing);
        summary.put("succeeded", counts.getOrDefault("SUCCEEDED", 0L));
        summary.put("unknown", counts.getOrDefault("UNKNOWN", 0L));
        summary.put("failed", failed);
        summary.put("succeededAmount", succeededAmount);
        summary.put("counts", counts);
        summary.put("source", "PAYMENT_RUNTIME");
        return summary;
    }

    private boolean applySuccess(PaymentIntent intent, PaymentAttempt attempt, Payment payment, String providerRef) {
        attempt.setStatus("SUCCESS");
        attempt.setResponseCode("0000");
        attempt.setResponseMessage(Boolean.TRUE.equals(attempt.getSimulated())
            ? "Payment succeeded (controlled PSP simulator)"
            : "Payment succeeded (PSP HTTP transport)");
        attemptRepository.save(attempt);
        intent.setStatus(STATUS_SUCCEEDED);
        intent.setAllowedActions("");
        intent.setLastFailureType(null);
        intentRepository.save(intent);
        boolean newlyPaid = !isPaidOrRefunded(payment.getStatus());
        if (newlyPaid) {
            payment.setStatus(PaymentStatus.SUCCESS.name());
            payment.setPaidAt(LocalDateTime.now());
            payment.setThirdPartyTxId(providerRef);
            if (payment.getChannel() == null) payment.setChannel(intent.getChannel());
            paymentRepository.save(payment);
            eventPublisher.publishPaymentPaid(payment.getPaymentNo(), intent.getOrderNo(), providerRef);
            eventPublisher.publishSettlementRecorded(payment.getPaymentNo(), intent.getIntentNo(),
                intent.getQuoteNo(), intent.getOrderNo(), payment.getAmount(), payment.getCurrency(),
                intent.getMerchantId(), intent.getTenantId(), providerRef,
                intent.getPolicyReleaseId(), intent.getPolicyVersion());
        }
        return newlyPaid;
    }

    private void notifyOrderPaymentSucceededAfterCommit(PaymentIntent intent, TransactionScope scope,
                                                        String authorization) {
        if (intent == null || intent.getOrderNo() == null || intent.getOrderNo().isBlank()) {
            return;
        }
        Runnable notify = () -> notifyOrderPaymentSucceeded(intent, scope, authorization);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notify.run();
                }
            });
        } else {
            notify.run();
        }
    }

    private void notifyOrderPaymentSucceeded(PaymentIntent intent, TransactionScope scope, String authorization) {
        if (commerceUrl == null || commerceUrl.isBlank()) {
            return;
        }
        try {
            String base = commerceUrl.replaceAll("/+$", "");
            Map<String, String> headers = new LinkedHashMap<>();
            if (authorization != null && !authorization.isBlank()) headers.put("Authorization", authorization);
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) headers.put("X-CE-Market-Id", scope.getMarketId());
            if (scope.getSellingEntityId() != null) headers.put("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("paymentNo", intent.getPaymentNo());
            body.put("intentNo", intent.getIntentNo());
            InternalHttpClient.Response response = InternalHttpClient.postJson(
                base + "/api/v1/orders/" + intent.getOrderNo().trim() + "/payment-succeeded",
                objectMapper.writeValueAsString(body), headers, Duration.ofSeconds(3));
            if (response.status() < 200 || response.status() >= 300) {
                log.warn("Commerce order payment-succeeded sync returned HTTP {} for order {}: {}",
                    response.status(), intent.getOrderNo(), response.body());
            }
        } catch (Exception e) {
            log.warn("Failed to sync paid status to commerce order {}: {}", intent.getOrderNo(), e.getMessage());
        }
    }

    private void applyFailure(PaymentIntent intent, PaymentAttempt attempt, Payment payment,
                              String responseCode, String message) {
        if (isPaidOrRefunded(payment.getStatus())) {
            // Never downgrade a succeeded payment because of a late decline / out-of-order query.
            attempt.setStatus("FAILED");
            attempt.setResponseCode("IGNORED_LATE_DECLINE");
            attempt.setResponseMessage("Ignored decline for already succeeded payment");
            attemptRepository.save(attempt);
            return;
        }
        attempt.setStatus("FAILED");
        attempt.setResponseCode(responseCode);
        attempt.setResponseMessage(message);
        attemptRepository.save(attempt);
        intent.setStatus(STATUS_FAILED);
        intent.setAllowedActions("RETRY_PAYMENT,SAVE_BASKET");
        intent.setLastFailureType("DECLINED");
        intentRepository.save(intent);
        payment.setStatus(PaymentStatus.FAILED.name());
        paymentRepository.save(payment);
        eventPublisher.publishPaymentFailed(payment.getPaymentNo(), "DECLINED");
    }

    private void applyUnknown(PaymentIntent intent, PaymentAttempt attempt, String attemptStatus, String message) {
        attempt.setStatus(attemptStatus);
        attempt.setResponseCode("UNKNOWN");
        attempt.setResponseMessage(message);
        attemptRepository.save(attempt);
        intent.setStatus(STATUS_UNKNOWN);
        intent.setAllowedActions("QUERY_ORIGINAL_REFERENCE,CREATE_PENDING_CONFIRMATION,SAVE_BASKET");
        intent.setLastFailureType(attemptStatus);
        intentRepository.save(intent);
        // Payment stays PAYING: never mark failed or succeeded until the original reference is queried.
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

    private void requireNonGroupTenant(TransactionScope scope) {
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial payment intents");
        }
    }

    private PaymentIntent requireIntent(TransactionScope scope, String intentNo) {
        if (intentNo == null || intentNo.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "intentNo is required");
        }
        return intentRepository.findByTenantIdAndIntentNo(scope.getTenantId(), intentNo.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Payment intent not found: " + intentNo));
    }

    private JsonNode verifyOrder(TransactionScope scope, String orderNo, String quoteNo,
                                 JsonNode verifiedQuote, String authorization) {
        if (commerceUrl == null || commerceUrl.isBlank()) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Order verification service is not configured; refusing unverified payment intent");
        }
        if (authorization == null || authorization.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authorization is required to verify order " + orderNo);
        }
        try {
            String base = commerceUrl.replaceAll("/+$", "");
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("Authorization", authorization);
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) headers.put("X-CE-Market-Id", scope.getMarketId());
            if (scope.getSellingEntityId() != null) headers.put("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
            InternalHttpClient.Response response = InternalHttpClient.get(
                base + "/api/v1/orders/" + orderNo.trim(), headers, Duration.ofSeconds(3));
            if (response.status() == 404) {
                throw new DcException(DcErrorCode.NOT_FOUND, "Order not found: " + orderNo);
            }
            if (response.status() == 403) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Order does not belong to the current scope");
            }
            if (response.status() < 200 || response.status() >= 300) {
                throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                    "Order verification failed with status " + response.status());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            if (data.isMissingNode() || data.isNull()) {
                throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, "Order verification returned no data");
            }
            String orderTenant = text(data, "tenantId");
            if (orderTenant != null && !orderTenant.equals(scope.getTenantId())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Order belongs to another tenant");
            }
            if (verifiedQuote != null) {
                BigDecimal qAmt = verifiedQuote.hasNonNull("totalAmount")
                    ? verifiedQuote.path("totalAmount").decimalValue() : null;
                BigDecimal oAmt = data.hasNonNull("totalAmount")
                    ? data.path("totalAmount").decimalValue() : null;
                if (qAmt != null && oAmt != null && qAmt.compareTo(oAmt) != 0) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Order total does not match the verified quote");
                }
                String qCur = upper(text(verifiedQuote, "currency"));
                String oCur = upper(text(data, "currency"));
                if (qCur != null && oCur != null && !qCur.equals(oCur)) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "Order currency does not match the verified quote");
                }
            }
            return data;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Order verification dependency unavailable: " + e.getMessage());
        }
    }

    private JsonNode verifyQuote(TransactionScope scope, String quoteNo, String authorization) {
        if (!verifyQuote) {
            return null;
        }
        if (commerceUrl == null || commerceUrl.isBlank()) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Quote verification service is not configured; refusing unverified payment intent");
        }
        if (authorization == null || authorization.isBlank()) {
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authorization is required to verify quote " + quoteNo);
        }
        try {
            String base = commerceUrl.replaceAll("/+$", "");
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("Authorization", authorization);
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) headers.put("X-CE-Market-Id", scope.getMarketId());
            InternalHttpClient.Response response = InternalHttpClient.get(
                base + "/api/v1/quotes/" + quoteNo.trim(), headers, Duration.ofSeconds(3));
            if (response.status() == 404) {
                throw new DcException(DcErrorCode.NOT_FOUND, "Quote not found: " + quoteNo);
            }
            if (response.status() == 403) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Quote does not belong to the current tenant scope");
            }
            if (response.status() < 200 || response.status() >= 300) {
                throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                    "Quote verification failed with status " + response.status());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode data = root.has("data") ? root.path("data") : root;
            if (data.isMissingNode() || data.isNull()) {
                throw new DcException(DcErrorCode.DOWNSTREAM_ERROR, "Quote verification returned no data");
            }
            String quoteTenant = text(data, "tenantId");
            if (quoteTenant != null && !quoteTenant.equals(scope.getTenantId())) {
                throw new DcException(DcErrorCode.FORBIDDEN, "Quote belongs to another tenant");
            }
            return data;
        } catch (DcException e) {
            throw e;
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DOWNSTREAM_ERROR,
                "Quote verification dependency unavailable: " + e.getMessage());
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
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) headers.put("X-CE-Maison-Id", scope.getMaisonId());
            if (authorization != null && !authorization.isBlank()) headers.put("Authorization", authorization);
            InternalHttpClient.postJson(base + "/api/v1/traces/events",
                objectMapper.writeValueAsString(body), headers, Duration.ofSeconds(2));
        } catch (Exception e) {
            log.debug("Trace emission to commerce runtime skipped: {}", e.getMessage());
        }
    }

    public Map<String, Object> toView(PaymentIntent intent) {
        TransactionScope scope = TransactionScopeContext.get().orElse(null);
        String tenantId = scope == null ? intent.getTenantId() : scope.getTenantId();
        List<PaymentAttempt> attempts = attemptRepository
            .findByTenantIdAndIntentNoOrderByCreatedAtAsc(tenantId, intent.getIntentNo());
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", intent.getId());
        view.put("intentNo", intent.getIntentNo());
        view.put("tenantId", intent.getTenantId());
        view.put("maisonId", intent.getMaisonId());
        view.put("quoteNo", intent.getQuoteNo());
        view.put("orderNo", intent.getOrderNo());
        view.put("amount", intent.getAmount());
        view.put("currency", intent.getCurrency());
        view.put("merchantId", intent.getMerchantId());
        view.put("sellingEntityId", intent.getSellingEntityId());
        view.put("channel", intent.getChannel());
        view.put("paymentMethod", intent.getPaymentMethod());
        view.put("status", intent.getStatus());
        view.put("paymentNo", intent.getPaymentNo());
        view.put("paymentId", intent.getPaymentId());
        view.put("policyReleaseId", intent.getPolicyReleaseId());
        view.put("policyVersion", intent.getPolicyVersion());
        view.put("policyExpiresAt", intent.getPolicyExpiresAt());
        view.put("policyVerifiedAt", intent.getPolicyVerifiedAt());
        view.put("policySource", intent.getPolicySource());
        view.put("cartNo", intent.getCartNo());
        view.put("checkoutCartNo", intent.getCheckoutCartNo());
        view.put("lastFailureType", intent.getLastFailureType());
        view.put("allowedActions", splitActions(intent.getAllowedActions()));
        boolean allAttemptsSimulated = attempts.isEmpty()
            || attempts.stream().allMatch(a -> Boolean.TRUE.equals(a.getSimulated()));
        view.put("simulated", allAttemptsSimulated);
        Map<String, Object> refundView = new LinkedHashMap<>();
        List<PaymentRefund> refunds = paymentRefundRepository == null ? List.of()
            : paymentRefundRepository.findByTenantIdAndIntentNoOrderByCreatedAtDesc(intent.getTenantId(), intent.getIntentNo());
        BigDecimal refundedAmount = refunds.stream()
            .filter(r -> "SUCCEEDED".equals(r.getStatus()))
            .map(PaymentRefund::getAmount)
            .filter(java.util.Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        refundView.put("refundedAmount", refundedAmount);
        List<Map<String, Object>> refundViews = new ArrayList<>();
        for (PaymentRefund refund : refunds) {
            Map<String, Object> rv = new LinkedHashMap<>();
            rv.put("refundNo", refund.getRefundNo());
            rv.put("amount", refund.getAmount());
            rv.put("currency", refund.getCurrency());
            rv.put("status", refund.getStatus());
            rv.put("providerReference", refund.getProviderReference());
            rv.put("simulated", Boolean.TRUE.equals(refund.getSimulated()));
            rv.put("failureReason", refund.getFailureReason());
            rv.put("rmaNo", refund.getRmaNo());
            rv.put("createdAt", refund.getCreatedAt());
            refundViews.add(rv);
        }
        refundView.put("refunds", refundViews);
        Map<String, Object> traceRefs = new LinkedHashMap<>();
        traceRefs.put("intentNo", intent.getIntentNo());
        traceRefs.put("quoteNo", intent.getQuoteNo());
        traceRefs.put("orderNo", intent.getOrderNo());
        traceRefs.put("paymentNo", intent.getPaymentNo());
        view.put("traceReferences", traceRefs);

        List<Map<String, Object>> attemptViews = new ArrayList<>();
        for (PaymentAttempt attempt : attempts) {
            Map<String, Object> av = new LinkedHashMap<>();
            av.put("attemptNo", attempt.getAttemptNo());
            av.put("provider", attempt.getProvider());
            av.put("status", attempt.getStatus());
            av.put("providerReference", attempt.getProviderReference());
            av.put("simulated", Boolean.TRUE.equals(attempt.getSimulated()));
            av.put("responseCode", attempt.getResponseCode());
            av.put("responseMessage", attempt.getResponseMessage());
            av.put("createdAt", attempt.getCreatedAt());
            av.put("updatedAt", attempt.getUpdatedAt());
            attemptViews.add(av);
        }
        view.put("attempts", attemptViews);
        view.put("attemptCount", attemptViews.size());

        if (intent.getPaymentId() != null || intent.getPaymentNo() != null) {
            Payment payment = intent.getPaymentId() != null
                ? paymentRepository.findById(intent.getPaymentId()).orElse(null)
                : paymentRepository.findByPaymentNo(intent.getPaymentNo()).orElse(null);
            if (payment != null) {
                Map<String, Object> pv = new LinkedHashMap<>();
                pv.put("paymentNo", payment.getPaymentNo());
                pv.put("status", payment.getStatus());
                pv.put("amount", payment.getAmount());
                pv.put("currency", payment.getCurrency());
                pv.put("method", payment.getPaymentMethod());
                pv.put("channel", payment.getChannel());
                pv.put("thirdPartyTxId", payment.getThirdPartyTxId());
                pv.put("paidAt", payment.getPaidAt());
                view.put("payment", pv);
                boolean refundableStatus = PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                    || PaymentStatus.PARTIAL_REFUNDED.name().equals(payment.getStatus());
                boolean refundable = refundEnabled && STATUS_SUCCEEDED.equals(intent.getStatus())
                    && refundableStatus
                    && payment.getAmount() != null
                    && refundedAmount.compareTo(payment.getAmount()) < 0;
                refundView.put("allowed", refundable);
                if (!refundEnabled) {
                    refundView.put("reason", "Payment refund workflow is disabled in this environment");
                } else if (!STATUS_SUCCEEDED.equals(intent.getStatus())) {
                    refundView.put("reason", "Only succeeded payment intents can be refunded");
                } else if (!refundable) {
                    refundView.put("reason", "Payment is fully refunded or not in a refundable state");
                }
            } else {
                refundView.put("allowed", false);
                refundView.put("reason", "Linked payment record is unavailable");
            }
        }
        if (!refundView.containsKey("allowed")) {
            refundView.put("allowed", false);
            refundView.put("reason", refundEnabled ? "Linked payment record is unavailable" : "Payment refund workflow is disabled in this environment");
        }
        view.put("refund", refundView);
        view.put("createdAt", intent.getCreatedAt());
        view.put("updatedAt", intent.getUpdatedAt());
        return view;
    }

    private String resolveMerchant(TransactionScope scope, String channel, String paymentMethod) {
        if (merchantRoutes != null && !merchantRoutes.isBlank()) {
            String method = paymentMethod == null ? "" : paymentMethod.trim();
            String ch = channel == null ? "" : channel.trim();
            String tenant = scope == null || scope.getTenantId() == null ? "" : scope.getTenantId().trim();
            String maison = scope == null || scope.getMaisonId() == null ? "" : scope.getMaisonId().trim();
            String sellingEntity = scope == null || scope.getSellingEntityId() == null ? "" : scope.getSellingEntityId().trim();
            java.util.List<String> candidates = new java.util.ArrayList<>();
            if (!tenant.isEmpty() && !maison.isEmpty() && !sellingEntity.isEmpty() && !ch.isEmpty() && !method.isEmpty()) {
                candidates.add(tenant + ":" + maison + ":" + sellingEntity + ":" + ch + ":" + method);
            }
            if (!maison.isEmpty() && !sellingEntity.isEmpty() && !ch.isEmpty() && !method.isEmpty()) {
                candidates.add(maison + ":" + sellingEntity + ":" + ch + ":" + method);
            }
            if (!maison.isEmpty() && !ch.isEmpty() && !method.isEmpty()) {
                candidates.add(maison + ":" + ch + ":" + method);
            }
            if (!tenant.isEmpty() && !method.isEmpty()) candidates.add(tenant + ":" + method);
            if (!maison.isEmpty() && !method.isEmpty()) candidates.add(maison + ":" + method);
            if (!sellingEntity.isEmpty() && !method.isEmpty()) candidates.add(sellingEntity + ":" + method);
            if (!ch.isEmpty() && !method.isEmpty()) candidates.add(ch + ":" + method);
            if (!method.isEmpty()) candidates.add(method);
            if (!ch.isEmpty()) candidates.add(ch);
            for (String entry : merchantRoutes.split(",")) {
                String item = entry.trim();
                if (item.isEmpty()) continue;
                int eq = item.indexOf('=');
                String key;
                String value;
                if (eq > 0) {
                    key = item.substring(0, eq).trim();
                    value = item.substring(eq + 1).trim();
                } else {
                    int colon = item.lastIndexOf(':');
                    if (colon <= 0 || colon == item.length() - 1) continue;
                    key = item.substring(0, colon).trim();
                    value = item.substring(colon + 1).trim();
                }
                if (value.isEmpty()) continue;
                for (String candidate : candidates) {
                    if (candidate.equalsIgnoreCase(key)) return value;
                }
            }
        }
        return defaultMerchantId;
    }

    private String hashIntentRequest(String quoteNo, String orderNo, BigDecimal amount, String currency,
                                     String merchantId, String channel, String paymentMethod, String tenantId) {
        String canonical = String.join("|",
            tenantId == null ? "" : tenantId,
            quoteNo == null ? "" : quoteNo,
            orderNo == null ? "" : orderNo,
            amount.toPlainString(),
            currency == null ? "" : currency,
            merchantId == null ? "" : merchantId,
            channel == null ? "" : channel,
            paymentMethod == null ? "" : paymentMethod);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean isPaidOrRefunded(String status) {
        return PaymentStatus.SUCCESS.name().equals(status)
            || PaymentStatus.REFUNDING.name().equals(status)
            || PaymentStatus.REFUNDED.name().equals(status)
            || PaymentStatus.PARTIAL_REFUNDED.name().equals(status);
    }

    private static List<String> splitActions(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> actions = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) actions.add(part.trim());
        }
        return actions;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) return null;
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    private static String upper(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String lower(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private static String text(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) return null;
        String value = String.valueOf(map.get(key)).trim();
        return value.isEmpty() ? null : value;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
