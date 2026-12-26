package com.deepcommerce.payment.application.callback;

import com.deepcommerce.payment.domain.entity.PaymentCallbackReceipt;
import com.deepcommerce.payment.domain.repository.PaymentCallbackReceiptRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Persists callback receipts. Accepted receipts join the business transaction so payment
 * state, outbox events and the receipt commit atomically. Rejections use a new transaction
 * so they survive the rollback caused by the rejected callback.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentCallbackReceiptService {

    private final PaymentCallbackReceiptRepository receiptRepository;

    public boolean alreadyProcessed(String eventKey) {
        return eventKey != null && receiptRepository.existsByEventKey(eventKey);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PaymentCallbackReceipt record(String provider, String eventKey, String paymentNo,
                                         String payloadHash, String outcome) {
        return receiptRepository.save(buildReceipt(provider, eventKey, paymentNo, payloadHash, outcome));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRejected(String provider, String eventKey, String paymentNo,
                               String payloadHash, String outcome) {
        String key = effectiveEventKey(provider, eventKey, payloadHash, outcome);
        if (receiptRepository.existsByEventKey(key)) {
            return;
        }
        try {
            receiptRepository.saveAndFlush(buildReceipt(provider, key, paymentNo, payloadHash, outcome));
        } catch (DataIntegrityViolationException duplicate) {
            log.debug("[CallbackReceipt] Duplicate rejected receipt ignored eventKey={}", key);
        }
    }

    private PaymentCallbackReceipt buildReceipt(String provider, String eventKey, String paymentNo,
                                                String payloadHash, String outcome) {
        PaymentCallbackReceipt receipt = new PaymentCallbackReceipt();
        receipt.setProvider(provider);
        receipt.setEventKey(effectiveEventKey(provider, eventKey, payloadHash, outcome));
        receipt.setPaymentNo(paymentNo);
        receipt.setPayloadHash(payloadHash);
        receipt.setOutcome(outcome);
        receipt.setReceivedAt(LocalDateTime.now());
        return receipt;
    }

    private String effectiveEventKey(String provider, String eventKey, String payloadHash, String outcome) {
        if (eventKey != null && !eventKey.isBlank()) {
            return eventKey;
        }
        return (provider == null ? "unknown" : provider) + ":" + outcome + ":"
            + (payloadHash == null ? "unknown" : payloadHash);
    }
}
