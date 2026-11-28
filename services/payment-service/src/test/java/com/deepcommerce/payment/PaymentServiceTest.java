package com.deepcommerce.payment;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private RefundRepository refundRepository;
    @Mock private PaymentChannelRegistry channelRegistry;
    @Mock private PaymentEventPublisher eventPublisher;
    @Mock private ObjectMapper objectMapper;

    @InjectMocks
    private PaymentService paymentService;

    // ========== Create Payment ==========

    @Test
    void shouldCreatePaymentWithPendingStatus() {
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment payment = paymentService.createPayment("ORD001", new BigDecimal("100.00"), "CNY", "ALIPAY");

        assertThat(payment.getPaymentNo()).isNotNull().hasSize(20);
        assertThat(payment.getStatus()).isEqualTo("PENDING");
        assertThat(payment.getOrderNo()).isEqualTo("ORD001");
        assertThat(payment.getExpiredAt()).isAfter(LocalDateTime.now().plusHours(23));
        verify(eventPublisher).publishPaymentCreated(any(), eq("ORD001"), any(), eq("CNY"));
    }

    // ========== Preauthorize ==========

    @Test
    void shouldPreauthorizePayment() {
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment payment = paymentService.preauthorize("ORD001", new BigDecimal("100.00"), "CNY", "CREDIT_CARD");

        assertThat(payment.getStatus()).isEqualTo("PREAUTHORIZED");
        verify(eventPublisher).publishPaymentPreauthorized(any(), eq("ORD001"), any());
    }

    @Test
    void shouldCancelPreauth() {
        Payment payment = createPayment(1L, "PREAUTHORIZED");
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.cancelPreauth("PMT001");

        assertThat(result.getStatus()).isEqualTo("CLOSED");
        verify(eventPublisher).publishPaymentPreauthCancelled("PMT001");
    }

    @Test
    void shouldThrowWhenCancelNonPreauth() {
        Payment payment = createPayment(1L, "SUCCESS");
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.cancelPreauth("PMT001"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not in preauthorized state");
    }

    // ========== Mark Paid ==========

    @Test
    void shouldMarkPendingPaymentAsPaid() {
        Payment payment = createPayment(1L, "PENDING");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.markPaid(1L, "TX123456");

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getThirdPartyTxId()).isEqualTo("TX123456");
        assertThat(result.getPaidAt()).isNotNull();
        verify(eventPublisher).publishPaymentPaid(any(), any(), eq("TX123456"));
    }

    @Test
    void shouldMarkProcessingPaymentAsPaid() {
        Payment payment = createPayment(1L, "PROCESSING");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.markPaid(1L, "TX123");

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    void shouldThrowWhenMarkPaidOnSuccessPayment() {
        Payment payment = createPayment(1L, "SUCCESS");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.markPaid(1L, "TX123"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not in pending state");
    }

    // ========== Close Payment ==========

    @Test
    void shouldClosePendingPayment() {
        Payment payment = createPayment(1L, "PENDING");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.closePayment(1L);

        assertThat(result.getStatus()).isEqualTo("CLOSED");
        verify(eventPublisher).publishPaymentClosed(any());
    }

    @Test
    void shouldThrowWhenCloseSuccessPayment() {
        Payment payment = createPayment(1L, "SUCCESS");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.closePayment(1L))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Cannot close completed payment");
    }

    // ========== Refund ==========

    @Test
    void shouldRefundFullAmount() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setAmount(new BigDecimal("100.00"));
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());
        when(refundRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Refund refund = paymentService.refund(1L, new BigDecimal("100.00"), "Customer request");

        assertThat(refund.getStatus()).isEqualTo("SUCCESS");
        assertThat(refund.getAmount()).isEqualTo(new BigDecimal("100.00"));
        verify(eventPublisher).publishPaymentRefunded(any(), any(), any());
    }

    @Test
    void shouldRefundPartialAmount() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setAmount(new BigDecimal("100.00"));
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());
        when(refundRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Refund refund = paymentService.refund(1L, new BigDecimal("30.00"), "Partial return");

        assertThat(refund.getStatus()).isEqualTo("SUCCESS");
        // Payment should be PARTIAL_REFUNDED
        verify(paymentRepository, times(2)).save(any());
    }

    @Test
    void shouldThrowWhenRefundExceedsAmount() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setAmount(new BigDecimal("100.00"));
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> paymentService.refund(1L, new BigDecimal("150.00"), "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("exceeds payment amount");
    }

    @Test
    void shouldThrowWhenRefundNonSuccessPayment() {
        Payment payment = createPayment(1L, "PENDING");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.refund(1L, new BigDecimal("10.00"), "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not successful");
    }

    // ========== Callback Fallback Parse ==========

    @Test
    void shouldFallbackParseSuccessCallback() throws Exception {
        Payment payment = createPayment(1L, "PROCESSING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        when(mockChannel.callback(any(), any())).thenReturn(null);
        when(channelRegistry.get("ALIPAY")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(objectMapper.readTree(anyString())).thenReturn(
                new ObjectMapper().readTree("{\"paymentNo\":\"PMT001\",\"status\":\"SUCCESS\",\"transactionId\":\"TX001\"}")
        );

        Payment result = paymentService.callback("ALIPAY",
                "{\"paymentNo\":\"PMT001\",\"status\":\"SUCCESS\"}", Map.of());

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    void shouldFallbackParseClosedCallback() throws Exception {
        Payment payment = createPayment(1L, "PROCESSING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        when(mockChannel.callback(any(), any())).thenReturn(null);
        when(channelRegistry.get("WECHAT")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(objectMapper.readTree(anyString())).thenReturn(
                new ObjectMapper().readTree("{\"out_trade_no\":\"PMT001\",\"trade_status\":\"TRADE_CLOSED\"}")
        );

        Payment result = paymentService.callback("WECHAT",
                "{\"out_trade_no\":\"PMT001\",\"trade_status\":\"TRADE_CLOSED\"}", Map.of());

        assertThat(result.getStatus()).isEqualTo("CLOSED");
    }

    // ========== Extend Expiry ==========

    @Test
    void shouldExtendExpiry() {
        Payment payment = createPayment(1L, "PENDING");
        LocalDateTime originalExpiry = payment.getExpiredAt();
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.extendExpiry(1L, 48);

        assertThat(result.getExpiredAt()).isAfter(originalExpiry);
    }

    @Test
    void shouldThrowWhenExtendSuccessPayment() {
        Payment payment = createPayment(1L, "SUCCESS");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.extendExpiry(1L, 48))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Cannot extend completed/closed payment");
    }

    // ========== Split Payment ==========

    @Test
    void shouldCreateSplitPayment() {
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.createSplitPayment(1L, "ORD001", new BigDecimal("50.00"), "CNY", "ALIPAY", "ALIPAY");

        assertThat(result.getParentId()).isEqualTo(1L);
        assertThat(result.getIsSplit()).isTrue();
        assertThat(result.getChannel()).isEqualTo("ALIPAY");
    }

    // ========== Helpers ==========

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
