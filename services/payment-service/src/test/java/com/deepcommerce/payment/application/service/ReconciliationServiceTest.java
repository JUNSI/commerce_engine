package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.entity.PaymentRefund;
import com.deepcommerce.payment.domain.entity.ReconciliationRecord;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
import com.deepcommerce.payment.domain.repository.PaymentRefundRepository;
import com.deepcommerce.payment.domain.repository.ReconciliationRecordRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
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
class ReconciliationServiceTest {

    @Mock ReconciliationRecordRepository recordRepository;
    @Mock PaymentIntentRepository intentRepository;
    @Mock PaymentRefundRepository refundRepository;

    ReconciliationService service;
    List<ReconciliationRecord> records = new ArrayList<>();
    Long seq = 1L;

    @BeforeEach
    void setUp() {
        service = new ReconciliationService(recordRepository, intentRepository, refundRepository);
        ReflectionTestUtils.setField(service, "reconciliationEnabled", true);
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").build());

        when(recordRepository.save(any())).thenAnswer(inv -> {
            ReconciliationRecord r = inv.getArgument(0);
            if (r.getId() == null) r.setId(seq++);
            if (r.getCreatedAt() == null) r.setCreatedAt(LocalDateTime.now());
            r.setUpdatedAt(LocalDateTime.now());
            records.add(r);
            return r;
        });
        when(recordRepository.findByTenantIdAndChannelAndStatementRef(any(), any(), any())).thenAnswer(inv -> {
            String tenant = inv.getArgument(0);
            String channel = inv.getArgument(1);
            String ref = inv.getArgument(2);
            return records.stream().filter(r -> tenant.equals(r.getTenantId())
                && channel.equals(r.getChannel()) && ref.equals(r.getStatementRef())
                && records.size() > 1).findFirst();
        });
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private PaymentIntent succeededIntent(String orderNo, String paymentNo, String amount) {
        PaymentIntent intent = new PaymentIntent();
        intent.setIntentNo("PINT-1");
        intent.setTenantId("maison-a");
        intent.setOrderNo(orderNo);
        intent.setPaymentNo(paymentNo);
        intent.setAmount(new BigDecimal(amount));
        intent.setCurrency("CNY");
        intent.setStatus("SUCCEEDED");
        return intent;
    }

    private ReconciliationService.StatementRequest statement(String ref, String orderNo, String amount) {
        ReconciliationService.StatementRequest req = new ReconciliationService.StatementRequest();
        req.setChannel("alipay");
        req.setProviderReference(ref);
        req.setOrderNo(orderNo);
        req.setAmount(new BigDecimal(amount));
        req.setCurrency("CNY");
        return req;
    }

    @Test
    void matchingPaymentStatementIsMatchedWithZeroDiff() {
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc("maison-a", "ORD-1"))
            .thenReturn(List.of(succeededIntent("ORD-1", "PAY-1", "100.00")));
        var view = service.importStatement(statement("STMT-1", "ORD-1", "100.00"), null);
        assertEquals("MATCHED", view.get("status"));
        assertEquals("PAYMENT", view.get("matchType"));
        assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) view.get("platformAmount")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) view.get("diffAmount")));
        assertEquals("PAY-1", view.get("paymentNo"));
        assertEquals("PAYMENT_RUNTIME", view.get("source"));
    }

    @Test
    void amountMismatchIsDiscrepancyAndUnknownOrderIsUnmatched() {
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc("maison-a", "ORD-1"))
            .thenReturn(List.of(succeededIntent("ORD-1", "PAY-1", "100.00")));
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc("maison-a", "ORD-NONE"))
            .thenReturn(List.of());

        var discrepancy = service.importStatement(statement("STMT-2", "ORD-1", "90.00"), null);
        assertEquals("DISCREPANCY", discrepancy.get("status"));
        assertEquals(0, new BigDecimal("-10.00").compareTo((BigDecimal) discrepancy.get("diffAmount")));

        var unmatched = service.importStatement(statement("STMT-3", "ORD-NONE", "50.00"), null);
        assertEquals("UNMATCHED", unmatched.get("status"));
        assertEquals("NONE", unmatched.get("matchType"));
        assertEquals(0, new BigDecimal("50.00").compareTo((BigDecimal) unmatched.get("diffAmount")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) unmatched.get("platformAmount")));
    }

    @Test
    void refundStatementMatchesPaymentRefundFact() {
        PaymentRefund refund = new PaymentRefund();
        refund.setRefundNo("PREF-1");
        refund.setTenantId("maison-a");
        refund.setPaymentNo("PAY-1");
        refund.setOrderNo("ORD-1");
        refund.setAmount(new BigDecimal("40.00"));
        refund.setCurrency("CNY");
        refund.setStatus("SUCCEEDED");
        when(refundRepository.findByTenantIdAndRefundNo("maison-a", "PREF-1")).thenReturn(Optional.of(refund));

        ReconciliationService.StatementRequest req = statement("STMT-4", "ORD-1", "40.00");
        req.setRefundNo("PREF-1");
        var view = service.importStatement(req, null);
        assertEquals("MATCHED", view.get("status"));
        assertEquals("REFUND", view.get("matchType"));
        assertEquals("PREF-1", view.get("refundNo"));
    }

    @Test
    void duplicateStatementWithDifferentAmountConflictsAndDisabledRejects() {
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(any(), any()))
            .thenReturn(List.of(succeededIntent("ORD-1", "PAY-1", "100.00")));
        var first = service.importStatement(statement("STMT-DUP", "ORD-1", "100.00"), null);
        when(recordRepository.findByTenantIdAndChannelAndStatementRef("maison-a", "alipay", "STMT-DUP"))
            .thenReturn(Optional.of(records.get(0)));
        var replay = service.importStatement(statement("STMT-DUP", "ORD-1", "100.00"), null);
        assertEquals(first.get("reconciliationNo"), replay.get("reconciliationNo"));
        DcException conflict = assertThrows(DcException.class,
            () -> service.importStatement(statement("STMT-DUP", "ORD-1", "90.00"), null));
        assertTrue(conflict.getMessage().contains("different amount"));

        ReflectionTestUtils.setField(service, "reconciliationEnabled", false);
        assertThrows(DcException.class, () -> service.importStatement(statement("STMT-NEW", "ORD-1", "100.00"), null));
    }

    @Test
    void listAndSummaryAreTenantScoped() {
        when(intentRepository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(any(), any()))
            .thenReturn(List.of(succeededIntent("ORD-1", "PAY-1", "100.00")));
        service.importStatement(statement("STMT-L1", "ORD-1", "100.00"), null);
        service.importStatement(statement("STMT-L2", "ORD-1", "80.00"), null);
        when(recordRepository.findByTenantIdOrderByCreatedAtDesc(eq("maison-a"), any(Pageable.class)))
            .thenAnswer(inv -> new PageImpl<>(records));
        when(recordRepository.findAll()).thenAnswer(inv -> new ArrayList<>(records));
        var page = service.listRecords(0, 10, null);
        assertEquals(2L, ((Number) page.get("total")).longValue());
        var summary = service.summary();
        assertEquals(2L, ((Number) summary.get("total")).longValue());
        @SuppressWarnings("unchecked")
        var counts = (java.util.Map<String, Long>) summary.get("counts");
        assertEquals(1L, counts.get("MATCHED"));
        assertEquals(1L, counts.get("DISCREPANCY"));
    }

    @Test
    void groupWorkspaceIsRejected() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").maisonId("group").build());
        assertThrows(DcException.class, () -> service.importStatement(statement("STMT-G", "ORD-1", "1.00"), null));
    }
}
