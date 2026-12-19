package com.deepcommerce.delivery;

import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import com.deepcommerce.delivery.application.service.DeliveryMethodService;
import com.deepcommerce.delivery.domain.repository.DeliveryMethodRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeliveryMethodServiceTest {

    @Mock
    private DeliveryMethodRepository repository;

    @InjectMocks
    private DeliveryMethodService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        DeliveryMethod e = new DeliveryMethod();
        e.setName("Test");
        e.setMethodCode("TEST");
        e.setProvider("self");
        e.setType("pickup");
        var entity = service.create(e);
        assertThat(entity).isNotNull();
        assertThat(entity.getMethodCode()).isEqualTo("TEST");
        assertThat(entity.getStatus()).isEqualTo("ACTIVE");
    }
}
