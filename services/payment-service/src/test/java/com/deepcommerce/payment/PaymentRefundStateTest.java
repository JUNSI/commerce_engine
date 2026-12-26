package com.deepcommerce.payment;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.transaction.PlatformTransactionManager;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentRefundStateTest {

    @Mock private PlatformTransactionManager transactions;
    @Mock private PaymentRepository paymentRepository;
    @Mock private RefundRepository refundRepository;
    @Mock private PaymentChannelRegistry channelRegistry;
    @Mock private PaymentEventPublisher eventPublisher;
    @Mock private ObjectMapper objectMapper;

    @InjectMocks
    private PaymentService paymentService;

    @ParameterizedTest
    @CsvSource({
            "0,30.00,PARTIAL_REFUNDED", "0,100.00,REFUNDED",
            "30.00,69.99,PARTIAL_REFUNDED", "30.00,70.00,REFUNDED"})
    void onlyConfirmedAmountsAccumulateAndPublish(String prior, String requested, String expected) {
        Payment payment = createPayment(1L, prior.equals("0") ? "SUCCESS" : "PARTIAL_REFUNDED");
        payment.setChannel("alipay");
        BigDecimal amount = new BigDecimal(requested);
        var history = new java.util.ArrayList<Refund>();
        if (!prior.equals("0")) history.add(previous(prior, "SUCCESS"));
        history.add(previous("1.00", "FAILED"));
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(refundRepository.findByPaymentId(1L)).thenReturn(history);
        var channel = mock(PaymentChannel.class);
        when(channelRegistry.get("alipay")).thenReturn(channel);
        when(channel.refund(eq(payment), eq(amount), eq("return"), anyString())).thenReturn(previous(requested, "SUCCESS"));
        when(refundRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Refund receipt = paymentService.refund(1L, amount, "return");

        assertThat(payment.getStatus()).isEqualTo(expected);
        assertThat(receipt.getPaymentId()).isEqualTo(1L);
        assertThat(receipt.getRefundNo()).isNotBlank();
        assertThat(receipt.getAmount()).isEqualByComparingTo(requested);
        var inOrder = inOrder(refundRepository, eventPublisher);
        inOrder.verify(refundRepository).save(receipt);
        inOrder.verify(eventPublisher).publishRefundRequested("PMT001", receipt.getRefundNo(), amount, "alipay");
        inOrder.verify(eventPublisher).publishPaymentRefunded("PMT001", receipt.getRefundNo(), amount);
        verifyNoMoreInteractions(eventPublisher);
    }

    private Refund previous(String amount, String status) {
        var refund = new Refund();
        refund.setPaymentId(1L);
        refund.setCurrency("CNY");
        refund.setStatus(status);
        refund.setAmount(new BigDecimal(amount));
        return refund;
    }

    @Test
    void invalidAmountNeverMutatesPaymentOrCallsProvider() {
        for (BigDecimal amount : java.util.Arrays.asList(null, BigDecimal.ZERO, new BigDecimal("-0.01"), new BigDecimal("0.001"))) {
            assertThatThrownBy(() -> paymentService.refund(1L, amount, "return")).isInstanceOf(DcException.class);
        }
        verifyNoInteractions(paymentRepository, refundRepository, channelRegistry, eventPublisher);
    }

    @Test
    void cannotRefundMoreThanRemainingBalance() {
        Payment payment = createPayment(1L, "PARTIAL_REFUNDED");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(refundRepository.findByPaymentId(1L)).thenReturn(List.of(previous("30.00", "SUCCESS")));
        assertThatThrownBy(() -> paymentService.refund(1L, new BigDecimal("70.01"), "return"))
                .isInstanceOf(DcException.class);
        assertThat(payment.getStatus()).isEqualTo("PARTIAL_REFUNDED");
        verify(paymentRepository, never()).save(any());
        verify(refundRepository, never()).save(any());
        verifyNoInteractions(channelRegistry, eventPublisher);
    }

    private Payment createPayment(Long id, String status) {
        Payment payment = new Payment();
        payment.setId(id);
        payment.setPaymentNo("PMT001");
        payment.setOrderNo("ORD001");
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("CNY");
        payment.setStatus(status);
        payment.setPaymentMethod("ALIPAY");
        payment.setExpiredAt(LocalDateTime.now().plusHours(24));
        return payment;
    }
}
