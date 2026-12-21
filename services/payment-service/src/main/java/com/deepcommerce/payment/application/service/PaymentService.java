package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.callback.CallbackPayloadUtils;
import com.deepcommerce.payment.application.callback.PaymentCallbackBindingPolicy;
import com.deepcommerce.payment.application.callback.PaymentCallbackReceiptService;
import com.deepcommerce.payment.application.callback.PaymentCallbackResult;
import com.deepcommerce.payment.application.callback.PaymentCallbackVerifier;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final PaymentChannelRegistry channelRegistry;
    private final PaymentEventPublisher eventPublisher;
    private final PaymentCallbackReceiptService callbackReceiptService;
    private final PaymentCallbackBindingPolicy callbackBindingPolicy;

    private java.util.Optional<String> scopeTenant() {
        return TransactionScopeContext.get()
                .map(TransactionScope::getTenantId)
                .filter(tenant -> tenant != null && !tenant.isBlank());
    }

    private void requireVisible(Payment payment) {
        scopeTenant().ifPresent(tenant -> {
            if (payment == null || !tenant.equals(payment.getTenantId())) {
                throw new DcException(DcErrorCode.PAYMENT_NOT_FOUND, "Payment not found");
            }
        });
    }

    public Payment findById(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND));
        requireVisible(payment);
        return payment;
    }

    public Page<Payment> listPayments(Pageable pageable, String status) {
        return listPayments(pageable, status, null);
    }

    public Page<Payment> listPayments(Pageable pageable, String status, String search) {
        java.util.Optional<String> tenant = scopeTenant();
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(java.util.Locale.ROOT);
        String normalizedSearch = search == null || search.isBlank()
            ? null : "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%";
        if (normalizedStatus != null || normalizedSearch != null) {
            return paymentRepository.searchPayments(tenant.orElse(null), normalizedStatus, normalizedSearch, pageable);
        }
        if (tenant.isPresent()) {
            return paymentRepository.findByTenantId(tenant.get(), pageable);
        }
        return paymentRepository.findAll(pageable);
    }

    @Transactional
    public Payment createPayment(String orderNo, BigDecimal amount, String currency, String paymentMethod) {
        Payment payment = new Payment();
        payment.setTenantId(scopeTenant().orElse(null));
        payment.setPaymentNo(UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        payment.setOrderNo(orderNo);
        payment.setAmount(amount);
        payment.setCurrency(currency);
        payment.setPaymentMethod(paymentMethod);
        payment.setStatus(PaymentStatus.CREATED.name());
        payment.setExpiredAt(LocalDateTime.now().plusHours(24));
        Payment saved = paymentRepository.save(payment);
        eventPublisher.publishPaymentCreated(saved.getPaymentNo(), orderNo, amount, currency);
        return saved;
    }

    @Transactional
    public Map<String, Object> initiatePayment(Long paymentId, String channel) {
        Payment payment = findById(paymentId);
        if (!PaymentStatus.CREATED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Payment is not in pending state");
        }
        PaymentChannel ch = channelRegistry.get(channel);
        payment.setChannel(channel);
        payment.setStatus(PaymentStatus.PAYING.name());
        paymentRepository.save(payment);
        eventPublisher.publishPaymentInitiated(payment.getPaymentNo(), channel);
        return ch.initiate(payment);
    }

    @Transactional
    public Payment callback(String channel, String payload, Map<String, String> headers) {
        String normalizedChannel = channel == null ? "" : channel.trim().toLowerCase(java.util.Locale.ROOT);
        PaymentChannel ch;
        try {
            ch = channelRegistry.get(channel);
        } catch (IllegalArgumentException e) {
            recordRejected(normalizedChannel, rejectionEventKey(normalizedChannel, payload, "UNSUPPORTED_CHANNEL"),
                null, PaymentCallbackVerifier.sha256(payload), "UNSUPPORTED_CHANNEL");
            throw new DcException(DcErrorCode.INVALID_REQUEST, e.getMessage());
        }

        PaymentCallbackResult result;
        try {
            result = ch.verifyAndParseCallback(payload, headers);
        } catch (DcException e) {
            recordRejected(CallbackPayloadUtils.normalizeProvider(channel),
                rejectionEventKey(channel, payload, "REJECTED"), null,
                PaymentCallbackVerifier.sha256(payload), "REJECTED");
            throw e;
        } catch (RuntimeException e) {
            recordRejected(CallbackPayloadUtils.normalizeProvider(channel),
                rejectionEventKey(channel, payload, "REJECTED"), null,
                PaymentCallbackVerifier.sha256(payload), "REJECTED");
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Callback verification failed: " + e.getMessage());
        }
        if (result == null) {
            recordRejected(CallbackPayloadUtils.normalizeProvider(channel),
                rejectionEventKey(channel, payload, "REJECTED"), null,
                PaymentCallbackVerifier.sha256(payload), "REJECTED");
            throw new DcException(DcErrorCode.PAYMENT_FAILED,
                "Callback processing rejected for channel: " + channel);
        }

        String provider = result.provider() != null
            ? result.provider() : CallbackPayloadUtils.normalizeProvider(channel);
        String payloadHash = result.payloadHash() != null
            ? result.payloadHash() : PaymentCallbackVerifier.sha256(payload);
        String eventKey = result.eventKey() != null && !result.eventKey().isBlank()
            ? result.eventKey()
            : CallbackPayloadUtils.eventKey(provider, result.paymentNo(), result.targetStatus(),
                result.thirdPartyTxId(), payloadHash);
        Payment payment = result.paymentNo() == null ? null
            : paymentRepository.findByPaymentNo(result.paymentNo()).orElse(null);
        if (payment == null) {
            recordRejected(provider, eventKey, result.paymentNo(), payloadHash, "UNKNOWN_PAYMENT");
            throw new DcException(DcErrorCode.PAYMENT_NOT_FOUND,
                "Unknown payment for callback: " + result.paymentNo());
        }
        try {
            callbackBindingPolicy.validate(provider, result, payment);
        } catch (DcException e) {
            recordRejected(provider, eventKey, payment.getPaymentNo(), payloadHash, "REJECTED_BINDING");
            throw e;
        }

        if (callbackReceiptService.alreadyProcessed(eventKey)) {
            log.info("[{}] Duplicate callback ignored eventKey={}", provider, eventKey);
            return payment;
        }

        String targetStatus = result.targetStatus();
        if (targetStatus == null) {
            saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "IGNORED");
            return payment;
        }
        String currentStatus = payment.getStatus();
        if (PaymentStatus.SUCCESS.name().equals(targetStatus)) {
            if (isPaidOrRefunded(currentStatus)) {
                saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "DUPLICATE");
                return payment;
            }
            if (!isPayableStatus(currentStatus)) {
                saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "IGNORED_TERMINAL");
                return payment;
            }
            payment.setStatus(PaymentStatus.SUCCESS.name());
            payment.setPaidAt(LocalDateTime.now());
            if (result.thirdPartyTxId() != null && !result.thirdPartyTxId().isBlank()) {
                payment.setThirdPartyTxId(result.thirdPartyTxId().trim());
            }
            if (payment.getChannel() == null || payment.getChannel().isBlank()) {
                payment.setChannel(channel);
            }
            Payment saved = paymentRepository.save(payment);
            saveReceipt(provider, eventKey, saved.getPaymentNo(), payloadHash, "SUCCESS");
            eventPublisher.publishPaymentPaid(saved.getPaymentNo(), saved.getOrderNo(), saved.getThirdPartyTxId());
            return saved;
        }
        if (PaymentStatus.CLOSED.name().equals(targetStatus)) {
            if (isPaidOrRefunded(currentStatus)) {
                log.warn("[{}] Ignoring late CLOSED callback for payment {} in status {}",
                    provider, payment.getPaymentNo(), currentStatus);
                saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "IGNORED_LATE");
                return payment;
            }
            if (!isPayableStatus(currentStatus)) {
                saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "DUPLICATE");
                return payment;
            }
            payment.setStatus(PaymentStatus.CLOSED.name());
            Payment saved = paymentRepository.save(payment);
            saveReceipt(provider, eventKey, saved.getPaymentNo(), payloadHash, "CLOSED");
            eventPublisher.publishPaymentClosed(saved.getPaymentNo());
            return saved;
        }
        saveReceipt(provider, eventKey, payment.getPaymentNo(), payloadHash, "IGNORED");
        return payment;
    }

    private void saveReceipt(String provider, String eventKey, String paymentNo,
                             String payloadHash, String outcome) {
        callbackReceiptService.record(provider, eventKey, paymentNo, payloadHash, outcome);
    }

    private void recordRejected(String provider, String eventKey, String paymentNo,
                                String payloadHash, String outcome) {
        try {
            callbackReceiptService.recordRejected(provider, eventKey, paymentNo, payloadHash, outcome);
        } catch (RuntimeException e) {
            log.warn("[{}] Failed to record rejected callback receipt eventKey={}: {}",
                provider, eventKey, e.getMessage());
        }
    }

    private String rejectionEventKey(String provider, String payload, String outcome) {
        String normalized = CallbackPayloadUtils.normalizeProvider(provider);
        return normalized + ":" + outcome + ":" + PaymentCallbackVerifier.sha256(payload);
    }

    private boolean isPaidOrRefunded(String status) {
        return PaymentStatus.SUCCESS.name().equals(status)
            || PaymentStatus.REFUNDING.name().equals(status)
            || PaymentStatus.REFUNDED.name().equals(status)
            || PaymentStatus.PARTIAL_REFUNDED.name().equals(status);
    }

    private boolean isPayableStatus(String status) {
        return status == null
            || PaymentStatus.CREATED.name().equals(status)
            || PaymentStatus.PAYING.name().equals(status)
            || PaymentStatus.PREAUTHORIZED.name().equals(status)
            || PaymentStatus.FAILED.name().equals(status)
            || "PENDING".equals(status)
            || "PROCESSING".equals(status);
    }

    @Transactional
    public Payment markPaid(Long id, String thirdPartyTxId) {
        Payment payment = findById(id);
        if (!isPayableStatus(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Payment is not in pending state");
        }
        payment.setStatus(PaymentStatus.SUCCESS.name());
        payment.setPaidAt(LocalDateTime.now());
        payment.setThirdPartyTxId(thirdPartyTxId);
        // Infer channel from paymentMethod if not set
        if (payment.getChannel() == null && payment.getPaymentMethod() != null) {
            String method = payment.getPaymentMethod().toLowerCase();
            payment.setChannel(switch (method) {
                case "alipay" -> "alipay";
                case "wechat_pay", "wechat-pay" -> "wechat-pay";
                case "unionpay" -> "unionpay";
                case "cod" -> "cod";
                default -> method;
            });
        }
        Payment saved = paymentRepository.save(payment);
        eventPublisher.publishPaymentPaid(saved.getPaymentNo(), saved.getOrderNo(), thirdPartyTxId);
        return saved;
    }

    @Transactional
    public Payment closePayment(Long id) {
        Payment payment = findById(id);
        if (PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                || PaymentStatus.REFUNDED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Cannot close completed payment");
        }
        payment.setStatus(PaymentStatus.CLOSED.name());
        Payment saved = paymentRepository.save(payment);
        eventPublisher.publishPaymentClosed(saved.getPaymentNo());
        return saved;
    }

    @Transactional
    public Refund refund(Long paymentId, BigDecimal amount, String reason) {
        Payment payment = findById(paymentId);
        if (!PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                && !PaymentStatus.PARTIAL_REFUNDED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Payment is not successful");
        }
        BigDecimal totalRefunded = refundRepository.findByPaymentId(paymentId).stream()
                .filter(r -> "SUCCESS".equals(r.getStatus()))
                .map(Refund::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalRefunded.add(amount).compareTo(payment.getAmount()) > 0) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Refund amount exceeds payment amount");
        }

        payment.setStatus(PaymentStatus.REFUNDING.name());
        paymentRepository.save(payment);

        Refund refund = new Refund();
        refund.setTenantId(payment.getTenantId() != null ? payment.getTenantId() : scopeTenant().orElse(null));
        refund.setPaymentId(paymentId);
        refund.setRefundNo(UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        refund.setAmount(amount);
        refund.setCurrency(payment.getCurrency());
        refund.setStatus("PENDING");
        refund.setReason(reason);
        refund.setChannel(payment.getChannel());

        // Call channel refund (mock or real)
        String channel = payment.getChannel();
        if (channel == null && payment.getPaymentMethod() != null) {
            String method = payment.getPaymentMethod().toLowerCase();
            channel = switch (method) {
                case "alipay" -> "alipay";
                case "wechat_pay", "wechat-pay" -> "wechat-pay";
                case "unionpay" -> "unionpay";
                case "cod" -> "cod";
                default -> method;
            };
        }
        PaymentChannel ch = channelRegistry.get(channel);
        Refund channelRefund = ch.refund(payment, amount, reason);
        boolean refundSucceeded = false;
        if (channelRefund != null) {
            refund.setStatus(channelRefund.getStatus());
            refund.setThirdPartyRefundId(channelRefund.getThirdPartyRefundId());
            log.info("[PaymentService] Channel refund success for payment {}, status={}", payment.getPaymentNo(), channelRefund.getStatus());
            if ("SUCCESS".equals(channelRefund.getStatus())) {
                refundSucceeded = true;
                boolean fullRefund = totalRefunded.add(amount).compareTo(payment.getAmount()) >= 0;
                payment.setStatus(fullRefund ? PaymentStatus.REFUNDED.name() : PaymentStatus.PARTIAL_REFUNDED.name());
                paymentRepository.save(payment);
            }
        }

        Refund saved = refundRepository.save(refund);
        eventPublisher.publishRefundRequested(payment.getPaymentNo(), saved.getRefundNo(), amount, payment.getChannel());
        if (refundSucceeded) {
            eventPublisher.publishPaymentRefunded(payment.getPaymentNo(), saved.getRefundNo(), amount);
        }
        return saved;
    }

    @Transactional
    public Map<String, Object> queryInstallmentPlans(Long paymentId, String channel) {
        Payment payment = findById(paymentId);
        PaymentChannel ch = channelRegistry.get(channel);
        return ch.queryInstallmentPlans(payment);
    }

    @Transactional
    public Payment createInstallmentPayment(String orderNo, BigDecimal amount, String currency,
                                            String channel, Integer periods, String plan) {
        Payment payment = createPayment(orderNo, amount, currency, channel + "_installment");
        payment.setChannel(channel);
        payment.setInstallmentPeriods(periods);
        payment.setInstallmentPlan(plan);
        return paymentRepository.save(payment);
    }

    @Transactional
    public Map<String, Object> generatePbl(Long paymentId, String channel) {
        Payment payment = findById(paymentId);
        PaymentChannel ch = channelRegistry.get(channel);
        String pblUrl = ch.generatePblLink(payment);
        String pblToken = UUID.randomUUID().toString();
        payment.setPblUrl(pblUrl);
        payment.setPblToken(pblToken);
        paymentRepository.save(payment);
        return Map.of(
            "payLink", pblUrl,
            "qrCode", "https://api.qrserver.com/v1/create-qr-code/?size=200x200&data=" + java.net.URLEncoder.encode(pblUrl, java.nio.charset.StandardCharsets.UTF_8),
            "token", pblToken,
            "expiresAt", payment.getExpiredAt().toString()
        );
    }

    @Transactional
    public Payment cancelPbl(Long paymentId) {
        Payment payment = findById(paymentId);
        if (payment.getPblToken() == null) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Not a PBL payment");
        }
        payment.setPblToken(null);
        payment.setPblUrl(null);
        payment.setStatus(PaymentStatus.CLOSED.name());
        return paymentRepository.save(payment);
    }

    @Transactional
    public Payment extendExpiry(Long paymentId, Integer hours) {
        Payment payment = findById(paymentId);
        if (PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                || PaymentStatus.CLOSED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Cannot extend completed/closed payment");
        }
        payment.setExpiredAt(LocalDateTime.now().plusHours(hours));
        return paymentRepository.save(payment);
    }

    @Transactional
    public Payment preauthorize(String orderNo, BigDecimal amount, String currency, String method) {
        Payment payment = new Payment();
        payment.setTenantId(scopeTenant().orElse(null));
        payment.setPaymentNo(UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        payment.setOrderNo(orderNo);
        payment.setAmount(amount);
        payment.setCurrency(currency);
        payment.setPaymentMethod(method);
        payment.setStatus(PaymentStatus.PREAUTHORIZED.name());
        payment.setExpiredAt(LocalDateTime.now().plusHours(24));
        Payment saved = paymentRepository.save(payment);
        eventPublisher.publishPaymentPreauthorized(saved.getPaymentNo(), orderNo, amount);
        log.info("Payment preauthorized: {} for order {}", saved.getPaymentNo(), orderNo);
        return saved;
    }

    @Transactional
    public Payment cancelPreauth(String paymentNo) {
        Payment payment = paymentRepository.findByPaymentNo(paymentNo)
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND));
        if (!PaymentStatus.PREAUTHORIZED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Payment is not in preauthorized state");
        }
        payment.setStatus(PaymentStatus.CLOSED.name());
        Payment saved = paymentRepository.save(payment);
        eventPublisher.publishPaymentPreauthCancelled(saved.getPaymentNo());
        log.info("Payment preauth cancelled: {}", saved.getPaymentNo());
        return saved;
    }

    @Transactional
    public Payment createSplitPayment(Long parentId, String orderNo, BigDecimal amount,
                                      String currency, String paymentMethod, String channel) {
        Payment payment = createPayment(orderNo, amount, currency, paymentMethod);
        payment.setParentId(parentId);
        payment.setIsSplit(true);
        payment.setChannel(channel);
        return paymentRepository.save(payment);
    }

    public List<Payment> findByOrderNo(String orderNo) {
        java.util.Optional<String> tenant = scopeTenant();
        if (tenant.isPresent()) {
            return paymentRepository.findByTenantIdAndOrderNo(tenant.get(), orderNo);
        }
        return paymentRepository.findByOrderNo(orderNo);
    }

    public List<Payment> findByOrderNos(List<String> orderNos) {
        if (orderNos == null || orderNos.isEmpty()) {
            return List.of();
        }
        List<String> clean = orderNos.stream()
            .filter(no -> no != null && !no.isBlank())
            .map(String::trim)
            .distinct()
            .limit(200)
            .toList();
        if (clean.isEmpty()) {
            return List.of();
        }
        java.util.Optional<String> tenant = scopeTenant();
        if (tenant.isPresent()) {
            return paymentRepository.findByTenantIdAndOrderNoIn(tenant.get(), clean);
        }
        return paymentRepository.findByOrderNoIn(clean);
    }

    public List<Payment> findSplitPayments(Long parentId) {
        java.util.Optional<String> tenant = scopeTenant();
        if (tenant.isPresent()) {
            return paymentRepository.findByTenantIdAndParentId(tenant.get(), parentId);
        }
        return paymentRepository.findByParentId(parentId);
    }
}
