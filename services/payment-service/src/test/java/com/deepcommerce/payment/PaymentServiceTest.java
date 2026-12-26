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
import org.springframework.transaction.PlatformTransactionManager;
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

    @Mock private PlatformTransactionManager transactions;
    @Mock private PaymentRepository paymentRepository;
    @Mock private RefundRepository refundRepository;
    @Mock private PaymentChannelRegistry channelRegistry;
    @Mock private PaymentEventPublisher eventPublisher;
    @Mock private ObjectMapper objectMapper;

    @InjectMocks
    private PaymentService paymentService;

    // ========== Create Payment ==========

    @Test
    void shouldCreatePaymentWithCreatedStatus() {
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment payment = paymentService.createPayment("ORD001", new BigDecimal("100.00"), "CNY", "ALIPAY");

        assertThat(payment.getPaymentNo()).isNotNull().hasSize(20);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CREATED.name());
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
    void shouldMarkCreatedPaymentAsPaid() {
        Payment payment = createPayment(1L, PaymentStatus.CREATED.name());
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment result = paymentService.markPaid(1L, "TX123456");

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getThirdPartyTxId()).isEqualTo("TX123456");
        assertThat(result.getPaidAt()).isNotNull();
        verify(eventPublisher).publishPaymentPaid(any(), any(), eq("TX123456"));
    }

    @Test
    void shouldMarkPayingPaymentAsPaid() {
        Payment payment = createPayment(1L, PaymentStatus.PAYING.name());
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
    void shouldCloseCreatedPayment() {
        Payment payment = createPayment(1L, PaymentStatus.CREATED.name());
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
        assertRefundRequested(new BigDecimal("100.00"), "Customer request");
    }

    @Test
    void shouldRefundPartialAmount() {
        assertRefundRequested(new BigDecimal("30.00"), "Partial return");
    }

    private void assertRefundRequested(BigDecimal amount, String reason) {
        Payment payment = createPayment(1L, PaymentStatus.SUCCESS.name());
        payment.setChannel("alipay");
        PaymentChannel channel = mock(PaymentChannel.class);
        Refund pending = new Refund();
        pending.setStatus("PENDING");
        pending.setThirdPartyRefundId("provider-request");
        when(channelRegistry.get("alipay")).thenReturn(channel);
        when(channel.refund(eq(payment), eq(amount), eq(reason), anyString())).thenReturn(pending);
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());
        when(refundRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Refund refund = paymentService.refund(1L, amount, reason);

        assertThat(refund.getStatus()).isEqualTo("PENDING");
        assertThat(refund.getRefundNo()).isNotBlank();
        assertThat(refund.getPaymentId()).isEqualTo(payment.getId());
        assertThat(refund.getAmount()).isEqualTo(amount);
        assertThat(refund.getCurrency()).isEqualTo(payment.getCurrency());
        assertThat(refund.getThirdPartyRefundId()).isEqualTo("provider-request");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDING.name());
        verify(channel).refund(payment, amount, reason, refund.getRefundNo());
        verify(paymentRepository).save(payment);
        verify(refundRepository).save(refund);
        verify(eventPublisher).publishRefundRequested(payment.getPaymentNo(), refund.getRefundNo(), amount, "alipay");
        verify(eventPublisher, never()).publishPaymentRefunded(any(), any(), any());
    }

    @Test
    void fullRefundRetainsTheExplicitChannelSuccessAndReference() {
        assertChannelReceipt("100.00");
    }

    @Test
    void partialRefundRetainsTheExplicitChannelSuccessAndReference() {
        assertChannelReceipt("30.00");
    }

    private void assertChannelReceipt(String requested) {
        Payment payment = createPayment(1L, PaymentStatus.SUCCESS.name());
        payment.setChannel("alipay");
        var amount = new BigDecimal(requested);
        PaymentChannel channel = mock(PaymentChannel.class);
        var confirmed = new Refund();
        confirmed.setStatus("SUCCESS");
        confirmed.setThirdPartyRefundId("external-ref");
        when(channelRegistry.get("alipay")).thenReturn(channel);
        when(channel.refund(eq(payment), eq(amount), eq("return"), anyString())).thenReturn(confirmed);
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());
        when(refundRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var receipt = paymentService.refund(1L, amount, "return");

        assertThat(receipt.getStatus()).isEqualTo("SUCCESS");
        assertThat(receipt.getAmount()).isEqualTo(amount);
        assertThat(receipt.getThirdPartyRefundId()).isEqualTo("external-ref");
        verify(paymentRepository, times(2)).save(payment);
        verify(refundRepository).save(receipt);
    }

    @Test
    void refundedEventCarriesTheOriginalPaymentRefundAndAmount() throws Exception {
        var outbox = mock(com.deepcommerce.platform.outbox.OutboxEventRepository.class);
        var mapper = new ObjectMapper();
        var publisher = new PaymentEventPublisher(outbox, mapper);
        publisher.publishPaymentRefunded("PMT001", "REF001", new BigDecimal("30.00"));
        var captured = org.mockito.ArgumentCaptor.forClass(com.deepcommerce.platform.outbox.OutboxEvent.class);
        verify(outbox).save(captured.capture());
        var event = captured.getValue();
        assertThat(event.getAggregateId()).isEqualTo("PMT001");
        assertThat(event.getEventType()).isEqualTo("payment.refunded.v1");
        var payload = mapper.readTree(event.getPayload());
        assertThat(payload.path("paymentNo").asText()).isEqualTo("PMT001");
        assertThat(payload.path("refundNo").asText()).isEqualTo("REF001");
        assertThat(payload.path("amount").decimalValue()).isEqualByComparingTo("30.00");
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
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS.name());
        verify(paymentRepository, never()).save(any());
        verify(refundRepository, never()).save(any());
        verifyNoInteractions(channelRegistry, eventPublisher);
    }

    @Test
    void shouldThrowWhenRefundNonSuccessPayment() {
        Payment payment = createPayment(1L, PaymentStatus.CREATED.name());
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.refund(1L, new BigDecimal("10.00"), "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("not successful");
    }

    // ========== Callback Fallback Parse ==========

    @Test
    void shouldFallbackParseSuccessCallback() throws Exception {
        Payment payment = createPayment(1L, PaymentStatus.PAYING.name());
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
        Payment payment = createPayment(1L, PaymentStatus.PAYING.name());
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
        Payment payment = createPayment(1L, PaymentStatus.CREATED.name());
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
