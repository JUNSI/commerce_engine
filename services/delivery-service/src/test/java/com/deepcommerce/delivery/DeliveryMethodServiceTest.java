package com.deepcommerce.delivery;

import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import com.deepcommerce.delivery.application.service.DeliveryMethodService;
import com.deepcommerce.delivery.domain.repository.DeliveryMethodRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
        DeliveryMethod method = new DeliveryMethod();
        method.setMethodCode("TEST_STANDARD");
        method.setName("Test standard delivery");

        var entity = service.create(method);

        assertThat(entity.getMethodCode()).isEqualTo("TEST_STANDARD");
        assertThat(entity.getStatus()).isEqualTo("ACTIVE");
        verify(repository).save(method);
    }

    @Test
    void shouldRejectMissingMethodCodeBeforeSaving() {
        DeliveryMethod method = new DeliveryMethod();
        method.setName("Test standard delivery");

        assertThatThrownBy(() -> service.create(method))
                .isInstanceOfSatisfying(DcException.class,
                        failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
        verifyNoInteractions(repository);
    }
}
