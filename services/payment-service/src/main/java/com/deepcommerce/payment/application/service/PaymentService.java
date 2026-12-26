package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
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
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactions;

    public Payment findById(Long id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.PAYMENT_NOT_FOUND));
    }

    public Page<Payment> listPayments(Pageable pageable, String status) {
        if (status != null && !status.isEmpty()) {
            return paymentRepository.findByStatus(status, pageable);
        }
        return paymentRepository.findAll(pageable);
    }

    @Transactional
    public Payment createPayment(String orderNo, BigDecimal amount, String currency, String paymentMethod) {
        Payment payment = new Payment();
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
        PaymentChannel ch = channelRegistry.get(channel);
        Payment payment = ch.callback(payload, headers);
        if (payment == null) {
            log.warn("[{}] Callback processed but no payment returned (stub)", channel);
            // Fallback: try to parse paymentNo from payload and lookup existing payment
            payment = fallbackParse(payload);
            if (payment == null) {
                throw new DcException(DcErrorCode.PAYMENT_FAILED, "Callback processing not implemented for channel: " + channel);
            }
        }
        Payment saved = paymentRepository.save(payment);
        if (com.deepcommerce.payment.domain.entity.PaymentStatus.SUCCESS.name().equals(saved.getStatus())) {
            eventPublisher.publishPaymentPaid(saved.getPaymentNo(), saved.getOrderNo(), saved.getThirdPartyTxId());
        } else if (com.deepcommerce.payment.domain.entity.PaymentStatus.CLOSED.name().equals(saved.getStatus())) {
            eventPublisher.publishPaymentClosed(saved.getPaymentNo());
        }
        return saved;
    }

    private Payment fallbackParse(String payload) {
        try {
            com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(payload);
            String paymentNo = node.has("paymentNo") ? node.get("paymentNo").asText() :
                    (node.has("out_trade_no") ? node.get("out_trade_no").asText() : null);
            if (paymentNo == null) return null;
            Payment payment = paymentRepository.findByPaymentNo(paymentNo).orElse(null);
            if (payment == null) return null;
            String status = node.has("status") ? node.get("status").asText() :
                    (node.has("trade_status") ? node.get("trade_status").asText() : null);
            if ("SUCCESS".equalsIgnoreCase(status) || "TRADE_SUCCESS".equalsIgnoreCase(status)) {
                payment.setStatus(PaymentStatus.SUCCESS.name());
                payment.setPaidAt(LocalDateTime.now());
                payment.setThirdPartyTxId(node.has("transactionId") ? node.get("transactionId").asText() : "mock-tx");
            } else if ("CLOSED".equalsIgnoreCase(status) || "TRADE_CLOSED".equalsIgnoreCase(status)) {
                payment.setStatus(PaymentStatus.CLOSED.name());
            }
            return payment;
        } catch (Exception e) {
            log.warn("Fallback parse failed: {}", e.getMessage());
            return null;
        }
    }

    @Transactional
    public Payment markPaid(Long id, String thirdPartyTxId) {
        Payment payment = findById(id);
        if (!PaymentStatus.CREATED.name().equals(payment.getStatus())
                && !PaymentStatus.PAYING.name().equals(payment.getStatus())) {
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

    private record Reservation(Payment payment, Refund refund, boolean full, String previous, PaymentChannel channel) {}

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Refund refund(Long paymentId, BigDecimal amount, String reason) {
        return refund(paymentId, amount, reason, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Refund refund(Long paymentId, BigDecimal amount, String reason, String key) {
        if (key != null && key.isBlank()) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Blank refund command key");
        }
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Invalid refund amount");
        }
        // Commit the versioned payment and pending receipt before any irreversible channel action.
        // An ambiguous outcome must be reconciled, never automatically resubmitted.
        var tx = new TransactionTemplate(transactions);
        tx.setPropagationBehavior(Propagation.REQUIRES_NEW.value());
        String number = key == null ? null : commandNumber(paymentId, key);
        Reservation request = tx.execute(status -> reserve(paymentId, amount, reason, number));
        if (request.channel() == null) return request.refund();
        Refund response = request.channel().refund(request.payment(), amount, reason, request.refund().getRefundNo());
        return tx.execute(status -> complete(request, response));
    }

    // The legacy schema permits 32 characters. Scope a stable request number to a single payment.
    private static String commandNumber(Long paymentId, String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("refund:" + paymentId + ":" + key).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Reservation reserve(Long paymentId, BigDecimal amount, String reason, String number) {
        Payment payment = findById(paymentId);
        if (number != null) {
            var retained = refundRepository.findByRefundNo(number);
            if (retained.isPresent()) {
                Refund receipt = retained.get();
                if (!paymentId.equals(receipt.getPaymentId()) || amount.compareTo(receipt.getAmount()) != 0
                        || !Objects.equals(reason, receipt.getReason())
                        || !Objects.equals(payment.getCurrency(), receipt.getCurrency())) {
                    throw new DcException(DcErrorCode.PAYMENT_FAILED, "Refund key reused with different request");
                }
                return new Reservation(payment, receipt, false, null, null);
            }
        }
        if (!PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                && !PaymentStatus.PARTIAL_REFUNDED.name().equals(payment.getStatus())) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Payment is not successful");
        }
        List<Refund> history = refundRepository.findByPaymentId(paymentId);
        if (history.stream().anyMatch(r -> !"SUCCESS".equals(r.getStatus()) && !"FAILED".equals(r.getStatus()))) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Unresolved refund");
        }
        BigDecimal totalRefunded = history.stream()
                .filter(r -> "SUCCESS".equals(r.getStatus()))
                .map(Refund::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int balance = totalRefunded.add(amount).compareTo(payment.getAmount());
        if (balance > 0) {
            throw new DcException(DcErrorCode.PAYMENT_FAILED, "Refund amount exceeds payment amount");
        }

        String previous = payment.getStatus();
        payment.setStatus(PaymentStatus.REFUNDING.name());
        paymentRepository.save(payment);

        Refund refund = new Refund();
        refund.setPaymentId(paymentId);
        refund.setRefundNo(number != null ? number : UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
        refund.setAmount(amount);
        refund.setCurrency(payment.getCurrency());
        refund.setStatus("PENDING");
        refund.setReason(reason);
        refund.setChannel(payment.getChannel());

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
        refundRepository.saveAndFlush(refund);
        return new Reservation(payment, refund, balance == 0, previous, ch);
    }

    private Refund complete(Reservation request, Refund response) {
        Payment payment = request.payment();
        Refund refund = request.refund();
        BigDecimal amount = refund.getAmount();
        if (response != null) {
            if ((response.getRefundNo() != null && !refund.getRefundNo().equals(response.getRefundNo()))
                    || (response.getPaymentId() != null && !payment.getId().equals(response.getPaymentId()))
                    || (response.getAmount() != null && amount.compareTo(response.getAmount()) != 0)
                    || (response.getCurrency() != null && !refund.getCurrency().equals(response.getCurrency()))) {
                throw new DcException(DcErrorCode.PAYMENT_FAILED, "Refund response mismatch");
            }
            refund.setThirdPartyRefundId(response.getThirdPartyRefundId());
            if ("SUCCESS".equals(response.getStatus())) {
                refund.setStatus("SUCCESS");
                payment.setStatus(request.full() ? PaymentStatus.REFUNDED.name()
                        : PaymentStatus.PARTIAL_REFUNDED.name());
                paymentRepository.save(payment);
            } else if ("FAILED".equals(response.getStatus())
                    && refund.getRefundNo().equals(response.getRefundNo())) {
                // Only an explicit rejection bound to this reservation releases the payment.
                refund.setStatus("FAILED");
                payment.setStatus(request.previous());
                paymentRepository.save(payment);
            }
        }

        Refund saved = refundRepository.save(refund);
        eventPublisher.publishRefundRequested(payment.getPaymentNo(), saved.getRefundNo(), amount, payment.getChannel());
        if ("SUCCESS".equals(saved.getStatus())) {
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
        return paymentRepository.findByOrderNo(orderNo);
    }

    public List<Payment> findSplitPayments(Long parentId) {
        return paymentRepository.findByParentId(parentId);
    }
}
