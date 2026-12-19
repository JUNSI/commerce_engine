package com.deepcommerce.subscription;

import com.deepcommerce.subscription.domain.entity.Subscription;
import com.deepcommerce.subscription.application.service.SubscriptionService;
import com.deepcommerce.subscription.domain.repository.SubscriptionRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    @Mock
    private SubscriptionRepository repository;

    @InjectMocks
    private SubscriptionService service;

    @Test
    void rejectsMissingBillingCycleBeforeSaving() {
        for (String cycle : new String[]{null, " "}) {
            var plan = new Subscription();
            plan.setPlanName("Test");
            plan.setBillingCycle(cycle);
            assertThat(assertThrows(DcException.class, () -> service.create(plan)).getErrorCode())
                    .isEqualTo(DcErrorCode.INVALID_REQUEST);
            assertThat(plan.getSubscriptionNo()).isNull();
        }
        verifyNoInteractions(repository);
    }

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Subscription e = new Subscription();
        e.setPlanName("Test");
        e.setCustomerId("TEST-C");
        e.setPlanCode("TEST");
        e.setBillingCycle("monthly");
        var entity = service.create(e);
        assertThat(entity).isNotNull();
        assertThat(entity.getStartedAt()).isNotNull();
        assertThat(entity.getNextBillingAt()).isEqualTo(entity.getStartedAt().plusMonths(1));
    }

    @Test
    void providedDueDateCannotBypassCycleValidation() {
        for (String cycle : new String[]{"weekly", "MONTHLY", " yearly ", ""}) {
            var plan = new Subscription();
            plan.setBillingCycle(cycle);
            plan.setNextBillingAt(java.time.LocalDateTime.of(2030, 1, 1, 0, 0));
            assertThat(assertThrows(DcException.class, () -> service.create(plan)).getErrorCode())
                    .isEqualTo(DcErrorCode.INVALID_REQUEST);
            assertThat(plan.getSubscriptionNo()).isNull();
        }
        verifyNoInteractions(repository);
    }
}
