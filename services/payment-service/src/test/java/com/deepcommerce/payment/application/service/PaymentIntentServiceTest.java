package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentAttempt;
import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.repository.PaymentAttemptRepository;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentIntentServiceTest {

    @Mock PaymentIntentRepository intentRepository;
    @Mock PaymentAttemptRepository attemptRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock PaymentEventPublisher eventPublisher;

    PaymentIntentService service;
    AtomicReference<Payment> paymentRef = new AtomicReference<>();
    AtomicReference<PaymentIntent> intentRef = new AtomicReference<>();
    List<PaymentAttempt> attempts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new PaymentIntentService(intentRepository, attemptRepository, paymentRepository,
            eventPublisher, new ObjectMapper());
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "verifyQuote", false);
        ReflectionTestUtils.setField(service, "defaultMerchantId", "MERCH-CN-DEFAULT");
        ReflectionTestUtils.setField(service, "merchantRoutes", "");
        ReflectionTestUtils.setField(service, "commerceUrl", "");
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").build());

        when(paymentRepository.save(any())).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) p.setId(11L);
            paymentRef.set(p);
            return p;
        });
        lenient().when(paymentRepository.findById(11L)).thenAnswer(inv -> Optional.ofNullable(paymentRef.get()));
        lenient().when(paymentRepository.findByPaymentNo(any())).thenAnswer(inv -> Optional.ofNullable(paymentRef.get()));
        when(intentRepository.save(any())).thenAnswer(inv -> {
            PaymentIntent i = inv.getArgument(0);
            if (i.getId() == null) i.setId(1L);
            intentRef.set(i);
            return i;
        });
        lenient().when(intentRepository.findByTenantIdAndIntentNo(eq("maison-a"), any()))
            .thenAnswer(inv -> Optional.ofNullable(intentRef.get()));
        lenient().when(intentRepository.findByTenantIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(attemptRepository.save(any())).thenAnswer(inv -> {
            PaymentAttempt a = inv.getArgument(0);
            if (a.getId() == null) a.setId((long) (attempts.size() + 1));
            attempts.removeIf(existing -> existing.getAttemptNo().equals(a.getAttemptNo()));
            attempts.add(a);
            return a;
        });
        lenient().when(attemptRepository.findByTenantIdAndIntentNoOrderByCreatedAtAsc(eq("maison-a"), any()))
            .thenAnswer(inv -> new ArrayList<>(attempts));
        lenient().when(attemptRepository.findFirstByTenantIdAndIntentNoOrderByCreatedAtDesc(eq("maison-a"), any()))
            .thenAnswer(inv -> attempts.isEmpty() ? Optional.empty() : Optional.of(attempts.get(attempts.size() - 1)));
        lenient().when(attemptRepository.findByTenantIdAndIntentNoAndIdempotencyKey(any(), any(), any()))
            .thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private PaymentIntentService.IntentRequest intentRequest() {
        PaymentIntentService.IntentRequest req = new PaymentIntentService.IntentRequest();
        req.setOrderNo("ORD-1");
        req.setQuoteNo("QTE-1");
        req.setAmount(new BigDecimal("398.00"));
        req.setCurrency("CNY");
        req.setChannel("web");
        req.setPaymentMethod("ALIPAY");
        return req;
    }

    @Test
    void rejectsIntentWithoutQuoteOrOrderBindingAndWrongMerchant() {
        PaymentIntentService.IntentRequest empty = new PaymentIntentService.IntentRequest();
        empty.setAmount(new BigDecimal("10.00"));
        empty.setCurrency("CNY");
        assertThrows(DcException.class, () -> service.createIntent(empty, null));

        PaymentIntentService.IntentRequest wrongMerchant = intentRequest();
        wrongMerchant.setMerchantId("OTHER-MERCHANT");
        DcException error = assertThrows(DcException.class, () -> service.createIntent(wrongMerchant, null));
        assertTrue(error.getMessage().contains("Merchant does not match"));
    }

    @Test
    void unknownAttemptKeepsPaymentPendingThenQueryConvergesSuccessOnce() {
        Map<String, Object> created = service.createIntent(intentRequest(), null);
        String intentNo = String.valueOf(created.get("intentNo"));
        assertEquals("CREATED", created.get("status"));
        assertEquals("MERCH-CN-DEFAULT", created.get("merchantId"));
        verify(eventPublisher).publishPaymentCreated(any(), eq("ORD-1"), eq(new BigDecimal("398.00")), eq("CNY"));

        PaymentIntentService.AttemptRequest unknown = new PaymentIntentService.AttemptRequest();
        unknown.setProvider("alipay");
        unknown.setSimulateResult("unknown");
        Map<String, Object> afterUnknown = service.createAttempt(intentNo, unknown, null);
        assertEquals("UNKNOWN", afterUnknown.get("status"));
        @SuppressWarnings("unchecked")
        List<String> allowed = (List<String>) afterUnknown.get("allowedActions");
        assertTrue(allowed.contains("QUERY_ORIGINAL_REFERENCE"));
        assertEquals("PAYING", paymentRef.get().getStatus());
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());

        PaymentIntentService.AttemptRequest retry = new PaymentIntentService.AttemptRequest();
        retry.setProvider("alipay");
        retry.setSimulateResult("success");
        assertThrows(DcException.class, () -> service.createAttempt(intentNo, retry, null));

        Map<String, Object> converged = service.queryAttempt(intentNo, "original", null, null);
        assertEquals("SUCCEEDED", converged.get("status"));
        assertEquals("SUCCESS", paymentRef.get().getStatus());
        assertEquals(1, attempts.size());
        verify(eventPublisher, times(1)).publishPaymentPaid(any(), eq("ORD-1"), any());
        verify(eventPublisher, times(1)).publishSettlementRecorded(any(), eq(intentNo), eq("QTE-1"), eq("ORD-1"),
            any(), eq("CNY"), eq("MERCH-CN-DEFAULT"), eq("maison-a"), any(), any(), any());

        // Duplicate query after convergence must be idempotent and never double-pay.
        service.queryAttempt(intentNo, "original", null, null);
        verify(eventPublisher, times(1)).publishPaymentPaid(any(), any(), any());
        verify(eventPublisher, times(1)).publishSettlementRecorded(any(), any(), any(), any(), any(), any(),
            any(), any(), any(), any(), any());
    }

    @Test
    void declinedAttemptMarksPaymentFailedAndDoesNotCreateSecondPayment() {
        Map<String, Object> created = service.createIntent(intentRequest(), null);
        String intentNo = String.valueOf(created.get("intentNo"));
        PaymentIntentService.AttemptRequest declined = new PaymentIntentService.AttemptRequest();
        declined.setProvider("alipay");
        declined.setSimulateResult("declined");

        Map<String, Object> result = service.createAttempt(intentNo, declined, null);
        assertEquals("FAILED", result.get("status"));
        assertEquals("FAILED", paymentRef.get().getStatus());
        verify(paymentRepository, atLeast(2)).save(same(paymentRef.get()));
        verify(eventPublisher).publishPaymentFailed(any(), eq("DECLINED"));
        verify(eventPublisher, never()).publishPaymentPaid(any(), any(), any());
    }

    @Test
    void simulatorDisabledRejectsAttemptAttemptWithoutMutation() {
        Map<String, Object> created = service.createIntent(intentRequest(), null);
        String intentNo = String.valueOf(created.get("intentNo"));
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        PaymentIntentService.AttemptRequest attempt = new PaymentIntentService.AttemptRequest();
        attempt.setSimulateResult("success");
        DcException error = assertThrows(DcException.class, () -> service.createAttempt(intentNo, attempt, null));
        assertTrue(error.getMessage().contains("simulator is disabled"));
        assertTrue(attempts.isEmpty());
    }

    @Test
    void searchListPagingAndSummaryUseServerScopedQueries() {
        Map<String, Object> created = service.createIntent(intentRequest(), null);
        String intentNo = String.valueOf(created.get("intentNo"));
        PaymentIntent saved = intentRef.get();
        when(intentRepository.searchIntents(eq("maison-a"), isNull(), isNull(), eq("SUCCEEDED"), eq("%ring%")))
            .thenReturn(List.of(saved));

        List<Map<String, Object>> matched = service.listIntents(null, null, "succeeded", "ring");
        assertEquals(1, matched.size());
        assertEquals(intentNo, matched.get(0).get("intentNo"));
        verify(intentRepository).searchIntents("maison-a", null, null, "SUCCEEDED", "%ring%");

        Map<String, Object> page = service.pageIntents(null, null, "SUCCEEDED", "ring", 0, 1);
        assertEquals(1, ((Number) page.get("total")).intValue());
        assertEquals(1, ((List<?>) page.get("content")).size());
        assertEquals(false, page.get("hasNext"));

        when(intentRepository.aggregateByStatus("maison-a")).thenReturn(List.of(
            new Object[]{"SUCCEEDED", 1L, new BigDecimal("398.00")},
            new Object[]{"FAILED", 2L, new BigDecimal("20.00")},
            new Object[]{"CLOSED", 1L, new BigDecimal("5.00")}));
        Map<String, Object> summary = service.summaryIntents();
        assertEquals(4L, ((Number) summary.get("total")).longValue());
        assertEquals(1L, ((Number) summary.get("succeeded")).longValue());
        assertEquals(3L, ((Number) summary.get("failed")).longValue());
        assertEquals(0, new BigDecimal("398.00").compareTo((BigDecimal) summary.get("succeededAmount")));
        assertEquals("PAYMENT_RUNTIME", summary.get("source"));
    }
}
