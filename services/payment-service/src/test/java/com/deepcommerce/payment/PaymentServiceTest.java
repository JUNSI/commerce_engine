package com.deepcommerce.payment;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.callback.PaymentCallbackBindingPolicy;
import com.deepcommerce.payment.application.callback.PaymentCallbackReceiptService;
import com.deepcommerce.payment.application.callback.PaymentCallbackResult;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.error.DcException;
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
    @Mock private PaymentCallbackReceiptService callbackReceiptService;
    @Mock private PaymentCallbackBindingPolicy callbackBindingPolicy;

    @InjectMocks
    private PaymentService paymentService;

    // ========== Create Payment ==========

    @Test
    void shouldCreatePaymentWithCreatedStatus() {
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment payment = paymentService.createPayment("ORD001", new BigDecimal("100.00"), "CNY", "ALIPAY");

        assertThat(payment.getPaymentNo()).isNotNull().hasSize(20);
        assertThat(payment.getStatus()).isEqualTo("CREATED");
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

    private PaymentChannel mockChannel(String name, String refundStatus) {
        PaymentChannel channel = mock(PaymentChannel.class);
        Refund result = new Refund();
        result.setStatus(refundStatus);
        result.setThirdPartyRefundId("TP-REFUND-1");
        when(channel.refund(any(), any(), any())).thenReturn(result);
        return channel;
    }

    @Test
    void shouldRefundFullAmount() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setAmount(new BigDecimal("100.00"));
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(refundRepository.findByPaymentId(1L)).thenReturn(Collections.emptyList());
        when(refundRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        PaymentChannel channel = mockChannel("alipay", "SUCCESS");
        when(channelRegistry.get("alipay")).thenReturn(channel);

        Refund refund = paymentService.refund(1L, new BigDecimal("100.00"), "Customer request");

        assertThat(refund.getStatus()).isEqualTo("SUCCESS");
        assertThat(refund.getAmount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(payment.getStatus()).isEqualTo("REFUNDED");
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
        PaymentChannel channel = mockChannel("alipay", "SUCCESS");
        when(channelRegistry.get("alipay")).thenReturn(channel);

        Refund refund = paymentService.refund(1L, new BigDecimal("30.00"), "Partial return");

        assertThat(refund.getStatus()).isEqualTo("SUCCESS");
        // Payment should transition to PARTIAL_REFUNDED
        assertThat(payment.getStatus()).isEqualTo("PARTIAL_REFUNDED");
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

    // ========== Callback Verification & Idempotency ==========

    @Test
    void shouldRejectUnverifiedSuccessCallbackInsteadOfFallbackParse() {
        Payment payment = createPayment(1L, "PROCESSING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(null);
        when(channelRegistry.get("alipay")).thenReturn(mockChannel);

        assertThatThrownBy(() -> paymentService.callback("alipay",
                "{\"paymentNo\":\"PMT001\",\"status\":\"SUCCESS\"}", Map.of()))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("rejected");

        assertThat(payment.getStatus()).isEqualTo("PROCESSING");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
        verify(callbackReceiptService).recordRejected(any(), any(), any(), any(), eq("REJECTED"));
    }

    @Test
    void shouldRejectUnverifiedClosedCallbackInsteadOfFallbackParse() {
        Payment payment = createPayment(1L, "PROCESSING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        when(mockChannel.verifyAndParseCallback(any(), any())).thenThrow(
                new DcException(DcErrorCode.FORBIDDEN, "Invalid callback signature"));
        when(channelRegistry.get("wechat-pay")).thenReturn(mockChannel);

        assertThatThrownBy(() -> paymentService.callback("wechat-pay",
                "{\"out_trade_no\":\"PMT001\",\"trade_status\":\"TRADE_CLOSED\"}", Map.of()))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Invalid callback signature");

        assertThat(payment.getStatus()).isEqualTo("PROCESSING");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentClosed(any());
        verify(callbackReceiptService).recordRejected(any(), any(), any(), any(), eq("REJECTED"));
    }

    @Test
    void shouldApplySuccessfulCallbackOnceAndPublishPaidEvent() {
        Payment payment = createPayment(1L, "PAYING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("wechat", "PMT001", "SUCCESS", "WX-TX-1",
            new BigDecimal("100.00"), "CNY", null, "wechat:PMT001:SUCCESS:WX-TX-1");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("wechat-pay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(callbackReceiptService.alreadyProcessed("wechat:PMT001:SUCCESS:WX-TX-1")).thenReturn(false);
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Payment saved = paymentService.callback("wechat-pay", "{}", Map.of());

        assertThat(saved.getStatus()).isEqualTo("SUCCESS");
        assertThat(saved.getThirdPartyTxId()).isEqualTo("WX-TX-1");
        assertThat(saved.getPaidAt()).isNotNull();
        verify(paymentRepository).save(payment);
        verify(eventPublisher).publishPaymentPaid("PMT001", "ORD001", "WX-TX-1");
        verify(callbackReceiptService).record("wechat", "wechat:PMT001:SUCCESS:WX-TX-1",
            "PMT001", result.payloadHash(), "SUCCESS");
    }

    @Test
    void shouldIgnoreDuplicateCallbackReceiptWithoutDuplicateEvent() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("wechat", "PMT001", "SUCCESS", "WX-TX-1",
            new BigDecimal("100.00"), "CNY", null, "wechat:PMT001:SUCCESS:WX-TX-1");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("wechat-pay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(callbackReceiptService.alreadyProcessed("wechat:PMT001:SUCCESS:WX-TX-1")).thenReturn(true);

        Payment resultPayment = paymentService.callback("wechat-pay", "{}", Map.of());

        assertThat(resultPayment.getStatus()).isEqualTo("SUCCESS");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
        verify(callbackReceiptService, never()).record(any(), any(), any(), any(), any());
    }

    @Test
    void shouldNotOverwriteSuccessWithLateClosedCallback() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("alipay", "PMT001", "CLOSED", null,
            new BigDecimal("100.00"), "CNY", null, "alipay:PMT001:CLOSED:hash");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("alipay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(callbackReceiptService.alreadyProcessed("alipay:PMT001:CLOSED:hash")).thenReturn(false);

        Payment resultPayment = paymentService.callback("alipay", "{}", Map.of());

        assertThat(resultPayment.getStatus()).isEqualTo("SUCCESS");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentClosed(any());
        verify(callbackReceiptService).record("alipay", "alipay:PMT001:CLOSED:hash",
            "PMT001", result.payloadHash(), "IGNORED_LATE");
    }

    @Test
    void shouldKeepSuccessIdempotentWithoutDuplicateEvent() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("alipay", "PMT001", "SUCCESS", "ALI-TX-1",
            new BigDecimal("100.00"), "CNY", null, "alipay:PMT001:SUCCESS:ALI-TX-1");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("alipay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        when(callbackReceiptService.alreadyProcessed("alipay:PMT001:SUCCESS:ALI-TX-1")).thenReturn(false);

        Payment resultPayment = paymentService.callback("alipay", "{}", Map.of());

        assertThat(resultPayment.getStatus()).isEqualTo("SUCCESS");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
        verify(callbackReceiptService).record("alipay", "alipay:PMT001:SUCCESS:ALI-TX-1",
            "PMT001", result.payloadHash(), "DUPLICATE");
    }

    @Test
    void shouldRejectCallbackWithUnknownPaymentAndRecordReceipt() {
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("unionpay", "UNKNOWN", "SUCCESS", "UP-TX-1",
            new BigDecimal("100.00"), "CNY", null, "unionpay:UNKNOWN:SUCCESS:UP-TX-1");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("unionpay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("UNKNOWN")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.callback("unionpay", "{}", Map.of()))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Unknown payment");

        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
        verify(callbackReceiptService).recordRejected("unionpay", "unionpay:UNKNOWN:SUCCESS:UP-TX-1",
            "UNKNOWN", result.payloadHash(), "UNKNOWN_PAYMENT");
    }

    @Test
    void shouldRejectCallbackWhenBindingValidationFails() {
        Payment payment = createPayment(1L, "PAYING");
        payment.setPaymentNo("PMT001");
        PaymentChannel mockChannel = mock(PaymentChannel.class);
        PaymentCallbackResult result = callbackResult("alipay", "PMT001", "SUCCESS", "ALI-TX-1",
            new BigDecimal("999.00"), "CNY", null, "alipay:PMT001:SUCCESS:ALI-TX-1");
        when(mockChannel.verifyAndParseCallback(any(), any())).thenReturn(result);
        when(channelRegistry.get("alipay")).thenReturn(mockChannel);
        when(paymentRepository.findByPaymentNo("PMT001")).thenReturn(Optional.of(payment));
        doThrow(new DcException(DcErrorCode.INVALID_REQUEST, "Callback amount does not match payment"))
            .when(callbackBindingPolicy).validate(eq("alipay"), eq(result), eq(payment));

        assertThatThrownBy(() -> paymentService.callback("alipay", "{}", Map.of()))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("amount does not match");

        assertThat(payment.getStatus()).isEqualTo("PAYING");
        verify(paymentRepository, never()).save(any());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
        verify(callbackReceiptService).recordRejected("alipay", "alipay:PMT001:SUCCESS:ALI-TX-1",
            "PMT001", result.payloadHash(), "REJECTED_BINDING");
    }

    private PaymentCallbackResult callbackResult(String provider, String paymentNo, String targetStatus,
                                                 String txId, BigDecimal amount, String currency,
                                                 String merchantId, String eventKey) {
        return new PaymentCallbackResult(provider, paymentNo, targetStatus, txId, merchantId,
            amount, currency, null, eventKey, "hash-" + paymentNo);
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

    @Test
    void scopedReadsRejectPaymentsFromAnotherTenant() {
        Payment otherTenant = createPayment(1L, "SUCCESS");
        otherTenant.setTenantId("maison-b");
        when(paymentRepository.findById(1L)).thenReturn(Optional.of(otherTenant));
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        try {
            assertThatThrownBy(() -> paymentService.findById(1L))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("Payment not found");
        } finally {
            TransactionScopeContext.clear();
        }
    }

    @Test
    void scopedBatchOrderLookupUsesCurrentTenant() {
        Payment payment = createPayment(1L, "SUCCESS");
        payment.setOrderNo("ORD-1");
        payment.setTenantId("maison-a");
        when(paymentRepository.findByTenantIdAndOrderNoIn(eq("maison-a"), anyCollection()))
            .thenReturn(List.of(payment));
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        try {
            assertThat(paymentService.findByOrderNos(List.of("ORD-1", "ORD-1", "")))
                .extracting(Payment::getOrderNo).containsExactly("ORD-1");
            verify(paymentRepository).findByTenantIdAndOrderNoIn(eq("maison-a"), eq(List.of("ORD-1")));
        } finally {
            TransactionScopeContext.clear();
        }
    }
}
