package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.entity.PaymentRefund;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
import com.deepcommerce.payment.domain.repository.PaymentRefundRepository;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentRefundServiceTest {

    @Mock PaymentRefundRepository refundRepository;
    @Mock PaymentIntentRepository intentRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock PaymentEventPublisher eventPublisher;

    PaymentRefundService service;
    List<PaymentRefund> refunds = new ArrayList<>();
    PaymentIntent intent;
    Payment payment;
    Long refundSeq = 1L;

    @BeforeEach
    void setUp() {
        service = new PaymentRefundService(refundRepository, intentRepository, paymentRepository,
            eventPublisher, new ObjectMapper(), new org.springframework.mock.env.MockEnvironment());
        ReflectionTestUtils.setField(service, "refundEnabled", true);
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "commerceUrl", "");
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").build());

        intent = new PaymentIntent();
        intent.setId(1L);
        intent.setIntentNo("PINT-1");
        intent.setTenantId("maison-a");
        intent.setMaisonId("maison-a");
        intent.setOrderNo("ORD-1");
        intent.setQuoteNo("QTE-1");
        intent.setAmount(new BigDecimal("100.00"));
        intent.setCurrency("CNY");
        intent.setMerchantId("MERCH-1");
        intent.setStatus("SUCCEEDED");
        intent.setPaymentNo("PAY-1");
        intent.setPaymentId(11L);
        intent.setChannel("WEB");
        intent.setPaymentMethod("ALIPAY");

        payment = new Payment();
        payment.setId(11L);
        payment.setTenantId("maison-a");
        payment.setPaymentNo("PAY-1");
        payment.setOrderNo("ORD-1");
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("CNY");
        payment.setStatus("SUCCESS");
        payment.setChannel("WEB");
        payment.setPaymentMethod("ALIPAY");

        when(refundRepository.save(any())).thenAnswer(inv -> {
            PaymentRefund r = inv.getArgument(0);
            if (r.getId() == null) r.setId(refundSeq++);
            if (r.getCreatedAt() == null) r.setCreatedAt(LocalDateTime.now());
            r.setUpdatedAt(LocalDateTime.now());
            refunds.removeIf(existing -> existing.getRefundNo() != null
                && existing.getRefundNo().equals(r.getRefundNo()));
            refunds.add(r);
            return r;
        });
        when(refundRepository.findByTenantIdAndRefundNo(any(), any())).thenAnswer(inv -> {
            String tenant = inv.getArgument(0);
            String no = inv.getArgument(1);
            return refunds.stream().filter(r -> tenant.equals(r.getTenantId()) && no.equals(r.getRefundNo()))
                .findFirst();
        });
        when(refundRepository.findByTenantIdAndIdempotencyKey(any(), any())).thenAnswer(inv -> {
            String tenant = inv.getArgument(0);
            String key = inv.getArgument(1);
            return refunds.stream().filter(r -> tenant.equals(r.getTenantId()) && key.equals(r.getIdempotencyKey()))
                .findFirst();
        });
        when(refundRepository.findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(any(), any())).thenAnswer(inv -> {
            String tenant = inv.getArgument(0);
            String rma = inv.getArgument(1);
            return refunds.stream().filter(r -> tenant.equals(r.getTenantId()) && rma.equals(r.getRmaNo()))
                .reduce((a, b) -> b);
        });
        when(refundRepository.sumSucceededAmountByIntent(any(), any())).thenAnswer(inv -> {
            String tenant = inv.getArgument(0);
            String intentNo = inv.getArgument(1);
            return refunds.stream()
                .filter(r -> tenant.equals(r.getTenantId()) && intentNo.equals(r.getIntentNo())
                    && "SUCCEEDED".equals(r.getStatus()))
                .map(PaymentRefund::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        });
        when(intentRepository.findByTenantIdAndIntentNo(any(), any())).thenAnswer(inv ->
            "PINT-1".equals(inv.getArgument(1)) ? Optional.of(intent) : Optional.empty());
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(any(), any()))
            .thenReturn(List.of(intent));
        when(paymentRepository.findById(11L)).thenReturn(Optional.of(payment));
        when(paymentRepository.findByPaymentNo("PAY-1")).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private PaymentRefundService.RefundRequest request(String rmaNo, String amount, String simulate) {
        PaymentRefundService.RefundRequest req = new PaymentRefundService.RefundRequest();
        req.setRmaNo(rmaNo);
        req.setOrderNo("ORD-1");
        req.setAmount(new BigDecimal(amount));
        req.setCurrency("CNY");
        req.setReason("Customer return " + rmaNo);
        req.setSimulateResult(simulate);
        return req;
    }

    @Test
    void executesSimulatedPartialRefundAndIsIdempotentByRma() {
        var first = service.createRefund(request("RMA-1", "40.00", "success"), null, null);
        assertEquals("SUCCEEDED", first.get("status"));
        assertEquals("PARTIAL_REFUNDED", payment.getStatus());
        assertTrue(String.valueOf(first.get("refundNo")).startsWith("PREF-"));
        assertEquals(1, refunds.size());
        verify(eventPublisher, times(1)).publishRefundRequested(eq("PAY-1"), any(), eq(new BigDecimal("40.00")), eq("WEB"));
        verify(eventPublisher, times(1)).publishPaymentRefunded(eq("PAY-1"), any(), eq(new BigDecimal("40.00")));

        var replay = service.createRefund(request("RMA-1", "40.00", "success"), null, null);
        assertEquals(first.get("refundNo"), replay.get("refundNo"));
        assertEquals(1, refunds.size());
        verify(eventPublisher, times(1)).publishPaymentRefunded(any(), any(), any());
    }

    @Test
    void fullRefundMarksPaymentRefundedAndBlocksFurtherRefunds() {
        var result = service.createRefund(request("RMA-1", "100.00", "success"), null, null);
        assertEquals("SUCCEEDED", result.get("status"));
        assertEquals("REFUNDED", payment.getStatus());

        DcException excess = assertThrows(DcException.class,
            () -> service.createRefund(request("RMA-2", "1.00", "success"), null, null));
        assertTrue(excess.getMessage().contains("not refundable") || excess.getMessage().contains("exceeds"));
        assertEquals(1, refunds.size());
    }

    @Test
    void excessAmountAndDuplicateRmaWithDifferentAmountAreRejected() {
        DcException excess = assertThrows(DcException.class,
            () -> service.createRefund(request("RMA-X", "120.00", "success"), null, null));
        assertTrue(excess.getMessage().contains("exceeds refundable"));
        assertTrue(refunds.isEmpty());
        verifyNoInteractions(eventPublisher);

        service.createRefund(request("RMA-1", "40.00", "success"), null, null);
        DcException duplicate = assertThrows(DcException.class,
            () -> service.createRefund(request("RMA-1", "30.00", "success"), null, null));
        assertTrue(duplicate.getMessage().contains("different refund") || duplicate.getMessage().contains("Idempotency"));
        assertEquals(1, refunds.size());
    }

    @Test
    void unknownRefundKeepsPaymentSuccessAndQueryConvergesOnce() {
        var unknown = service.createRefund(request("RMA-U", "50.00", "unknown"), null, null);
        assertEquals("UNKNOWN", unknown.get("status"));
        assertEquals("SUCCESS", payment.getStatus());
        String refundNo = String.valueOf(unknown.get("refundNo"));

        var resolved = service.queryRefund(refundNo, "success", null);
        assertEquals("SUCCEEDED", resolved.get("status"));
        assertEquals("PARTIAL_REFUNDED", payment.getStatus());
        verify(eventPublisher, times(1)).publishPaymentRefunded(any(), any(), any());

        var replay = service.queryRefund(refundNo, "success", null);
        assertEquals("SUCCEEDED", replay.get("status"));
        verify(eventPublisher, times(1)).publishPaymentRefunded(any(), any(), any());
    }

    @Test
    void declinedRefundFailsWithoutMutatingPaymentStatus() {
        var failed = service.createRefund(request("RMA-D", "50.00", "declined"), null, null);
        assertEquals("FAILED", failed.get("status"));
        assertNotNull(failed.get("failureReason"));
        assertEquals("SUCCESS", payment.getStatus());
        verify(eventPublisher, never()).publishPaymentRefunded(any(), any(), any());
    }

    @Test
    void disabledWorkflowOrSimulatorRejectsWithoutMutation() {
        ReflectionTestUtils.setField(service, "refundEnabled", false);
        assertThrows(DcException.class, () -> service.createRefund(request("RMA-1", "10.00", "success"), null, null));
        ReflectionTestUtils.setField(service, "refundEnabled", true);
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        assertThrows(DcException.class, () -> service.createRefund(request("RMA-1", "10.00", "success"), null, null));
        assertTrue(refunds.isEmpty());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void groupWorkspaceIsRejected() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").maisonId("group").build());
        assertThrows(DcException.class, () -> service.createRefund(request("RMA-G", "10.00", "success"), null, null));
        assertTrue(refunds.isEmpty());
    }
}
