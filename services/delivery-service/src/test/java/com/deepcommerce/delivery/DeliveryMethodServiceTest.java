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

import java.math.BigDecimal;
import java.util.Optional;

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

    @Test
    void shouldRoundShippingFeeAfterAddingWeightCharge() {
        DeliveryMethod method = new DeliveryMethod();
        method.setBaseFee(new BigDecimal("8.00"));
        method.setWeightFeeRate(new BigDecimal("1.25"));
        when(repository.findById(1L)).thenReturn(Optional.of(method));

        var fee = service.calculateShippingFee(1L, new BigDecimal("25.00"), new BigDecimal("1.5"));

        assertThat(fee).isEqualByComparingTo("9.88");
    }

    @Test
    void shouldWaiveShippingFeeAtThreshold() {
        DeliveryMethod method = new DeliveryMethod();
        method.setBaseFee(new BigDecimal("8.00"));
        method.setWeightFeeRate(new BigDecimal("1.25"));
        method.setFreeThreshold(new BigDecimal("50.00"));
        when(repository.findById(1L)).thenReturn(Optional.of(method));

        var fee = service.calculateShippingFee(1L, new BigDecimal("50.00"), new BigDecimal("1.5"));

        assertThat(fee).isZero();
    }

    @Test
    void shouldRejectFeeLookupForMissingDeliveryMethod() {
        when(repository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.calculateShippingFee(1L, BigDecimal.TEN, null))
                .isInstanceOfSatisfying(DcException.class,
                        failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
    }
}
