package com.deepcommerce.subscription;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.subscription.application.service.SubscriptionService;
import com.deepcommerce.subscription.domain.entity.Subscription;
import com.deepcommerce.subscription.domain.repository.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    @Mock
    private SubscriptionRepository repository;

    @InjectMocks
    private SubscriptionService service;

    @ParameterizedTest
    @CsvSource({
            "monthly, 2026-02-28T09:00",
            "quarterly, 2026-04-30T09:00",
            "yearly, 2027-01-31T09:00"
    })
    void shouldCreateSubscriptionWithCalculatedBillingDate(String cycle, String billingDate) {
        Subscription subscription = new Subscription();
        subscription.setCustomerId("test-customer");
        subscription.setPlanCode("TEST_PLAN");
        subscription.setPlanName("Test plan");
        subscription.setBillingCycle(cycle);
        subscription.setStartedAt(LocalDateTime.parse("2026-01-31T09:00"));
        when(repository.save(subscription)).thenReturn(subscription);

        var created = service.create(subscription);

        assertThat(created.getSubscriptionNo()).startsWith("SUB");
        assertThat(created.getStatus()).isEqualTo("ACTIVE");
        assertThat(created.getPauseCount()).isZero();
        assertThat(created.getNextBillingAt()).isEqualTo(LocalDateTime.parse(billingDate));
        verify(repository).save(subscription);
    }

    @Test
    void shouldRenewFromExistingBillingDate() {
        Subscription subscription = new Subscription();
        subscription.setBillingCycle("monthly");
        subscription.setNextBillingAt(LocalDateTime.parse("2026-01-31T09:00"));
        when(repository.findById(42L)).thenReturn(Optional.of(subscription));
        when(repository.save(subscription)).thenReturn(subscription);

        var renewed = service.renew(42L);

        assertThat(renewed.getNextBillingAt()).isEqualTo(LocalDateTime.parse("2026-02-28T09:00"));
        verify(repository).save(subscription);
    }

    @Test
    void shouldPauseAndResumeWithoutResettingPauseCount() {
        Subscription subscription = new Subscription();
        LocalDateTime pauseUntil = LocalDateTime.parse("2027-01-31T09:00");
        when(repository.findById(42L)).thenReturn(Optional.of(subscription));
        when(repository.save(subscription)).thenReturn(subscription);

        var paused = service.pause(42L, pauseUntil);
        assertThat(paused.getStatus()).isEqualTo("PAUSED");
        assertThat(paused.getPausedUntil()).isEqualTo(pauseUntil);
        assertThat(paused.getPauseCount()).isEqualTo(1);

        var resumed = service.resume(42L);
        assertThat(resumed.getStatus()).isEqualTo("ACTIVE");
        assertThat(resumed.getPausedUntil()).isNull();
        assertThat(resumed.getPauseCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectPauseAtLimitBeforeSaving() {
        Subscription subscription = new Subscription();
        subscription.setPauseCount(subscription.getMaxPauses());
        when(repository.findById(42L)).thenReturn(Optional.of(subscription));

        assertThatThrownBy(() -> service.pause(42L, LocalDateTime.parse("2027-01-31T09:00")))
                .isInstanceOfSatisfying(DcException.class,
                        err -> assertThat(err.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
        assertThat(subscription.getStatus()).isEqualTo("ACTIVE");
        assertThat(subscription.getPausedUntil()).isNull();
        verify(repository, never()).save(any());
    }
}
