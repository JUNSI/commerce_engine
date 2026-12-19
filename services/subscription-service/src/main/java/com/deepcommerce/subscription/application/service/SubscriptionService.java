package com.deepcommerce.subscription.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.subscription.domain.entity.Subscription;
import com.deepcommerce.subscription.domain.repository.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubscriptionService {
    private static final Map<String, Period> BILLING_PERIODS = Map.of(
            "monthly", Period.ofMonths(1),
            "quarterly", Period.ofMonths(3),
            "yearly", Period.ofYears(1));

    private final SubscriptionRepository repository;

    public Subscription findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Subscription not found: " + id));
    }

    public Subscription findBySubscriptionNo(String subscriptionNo) {
        return repository.findBySubscriptionNo(subscriptionNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Subscription not found: " + subscriptionNo));
    }

    public Page<Subscription> listByCustomer(String customerId, Pageable pageable) {
        return repository.findByCustomerId(customerId, pageable);
    }

    public List<Subscription> findDueForBilling(LocalDateTime before) {
        return repository.findByStatusAndNextBillingAtLessThanEqual("ACTIVE", before).stream()
                .filter(sub -> {
                    if (sub.getBillingCycle() != null && BILLING_PERIODS.containsKey(sub.getBillingCycle())) {
                        return true;
                    }
                    log.warn("Skipping subscription {} with invalid billing cycle", sub.getId());
                    return false;
                })
                .toList();
    }

    @Transactional
    public Subscription create(Subscription subscription) {
        Period period = billingPeriod(subscription.getBillingCycle());
        subscription.setSubscriptionNo("SUB" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        subscription.setStatus("ACTIVE");
        subscription.setPauseCount(0);
        if (subscription.getStartedAt() == null) subscription.setStartedAt(LocalDateTime.now());
        if (subscription.getNextBillingAt() == null) {
            subscription.setNextBillingAt(subscription.getStartedAt().plus(period));
        }
        return repository.save(subscription);
    }

    @Transactional
    public Subscription update(Long id, Subscription update) {
        Subscription sub = findById(id);
        if (update.getBillingCycle() != null) {
            billingPeriod(update.getBillingCycle());
            sub.setBillingCycle(update.getBillingCycle());
        }
        if (update.getPlanName() != null) sub.setPlanName(update.getPlanName());
        if (update.getAmount() != null) sub.setAmount(update.getAmount());
        if (update.getPaymentMethod() != null) sub.setPaymentMethod(update.getPaymentMethod());
        if (update.getAutoRenew() != null) sub.setAutoRenew(update.getAutoRenew());
        if (update.getMaxPauses() != null) sub.setMaxPauses(update.getMaxPauses());
        return repository.save(sub);
    }

    @Transactional
    public Subscription cancel(Long id, String reason) {
        Subscription sub = findById(id);
        sub.setStatus("CANCELLED");
        sub.setCancelledAt(LocalDateTime.now());
        sub.setCancelReason(reason);
        return repository.save(sub);
    }

    @Transactional
    public Subscription pause(Long id, LocalDateTime until) {
        Subscription sub = findById(id);
        if (sub.getPauseCount() >= sub.getMaxPauses()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Pause limit exceeded");
        }
        sub.setStatus("PAUSED");
        sub.setPausedUntil(until);
        sub.setPauseCount(sub.getPauseCount() + 1);
        return repository.save(sub);
    }

    @Transactional
    public Subscription resume(Long id) {
        Subscription sub = findById(id);
        sub.setStatus("ACTIVE");
        sub.setPausedUntil(null);
        return repository.save(sub);
    }

    @Transactional
    public Subscription renew(Long id) {
        Subscription sub = findById(id);
        Period period = billingPeriod(sub.getBillingCycle());
        sub.setNextBillingAt(sub.getNextBillingAt().plus(period));
        return repository.save(sub);
    }

    private static Period billingPeriod(String cycle) {
        if (cycle == null || cycle.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "billingCycle is required");
        }
        Period period = BILLING_PERIODS.get(cycle);
        if (period == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Unsupported billingCycle");
        }
        return period;
    }
}
