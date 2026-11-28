package com.deepcommerce.subscription;

import com.deepcommerce.subscription.domain.entity.Subscription;
import com.deepcommerce.subscription.application.service.SubscriptionService;
import com.deepcommerce.subscription.domain.repository.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {

    @Mock
    private SubscriptionRepository repository;

    @InjectMocks
    private SubscriptionService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Subscription e = new Subscription();
        e.setPlanName("Test");
        var entity = service.create(e);
        assertThat(entity).isNotNull();
    }
}
