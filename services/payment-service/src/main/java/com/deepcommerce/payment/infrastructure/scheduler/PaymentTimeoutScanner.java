package com.deepcommerce.payment.infrastructure.scheduler;

import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Scans for expired PENDING/PROCESSING payments and auto-closes them.
 */
@Slf4j
@Component
@Profile("payment-worker")
@RequiredArgsConstructor
public class PaymentTimeoutScanner {

    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;

    @Scheduled(fixedDelay = 60_000)
    @SchedulerLock(name = "paymentTimeoutScanner", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Transactional
    public void scanAndCloseExpiredPayments() {
        LocalDateTime now = LocalDateTime.now();
        List<Payment> expiredPending = paymentRepository.findByStatusAndExpiredAtBefore(
                PaymentStatus.CREATED.name(), now);
        List<Payment> expiredProcessing = paymentRepository.findByStatusAndExpiredAtBefore(
                PaymentStatus.PAYING.name(), now);

        int total = expiredPending.size() + expiredProcessing.size();
        if (total == 0) {
            return;
        }

        log.info("Found {} expired payments to close", total);
        for (Payment payment : expiredPending) {
            closeSafe(payment);
        }
        for (Payment payment : expiredProcessing) {
            closeSafe(payment);
        }
    }

    private void closeSafe(Payment payment) {
        try {
            paymentService.closePayment(payment.getId());
            log.info("Auto-closed expired payment {}", payment.getPaymentNo());
        } catch (Exception e) {
            log.error("Failed to auto-close expired payment {}: {}", payment.getPaymentNo(), e.getMessage());
        }
    }
}
