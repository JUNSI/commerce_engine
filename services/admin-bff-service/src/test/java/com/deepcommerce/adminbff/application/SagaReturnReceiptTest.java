package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SagaReturnReceiptTest {
    @Mock PaymentServiceClient client;
    @Mock PaymentRepository payments;
    @Mock PaymentTransactionRepository transactions;
    @Mock OrderRepository orders;
    @Mock OrderItemRepository items;
    @Mock OrderStatusHistoryRepository history;
    @Mock SagaInstanceRepository instances;
    @Mock SagaStepLogRepository logs;
    @Mock SagaDefinitionRepository definitions;
    @Mock ReservationRepository reservations;
    @Mock StockRepository stocks;
    @InjectMocks SagaService service;

    private final Payment payment = new Payment();
    private final OrderEntity order = new OrderEntity();
    private final SagaInstance saga = new SagaInstance();
    private final BigDecimal amount = new BigDecimal("19.90");

    @BeforeEach
    void setup() {
        saga.setId(31L);
        saga.setSagaType("ORDER_RETURN");
        saga.setOrderNo("ORD-7");
        saga.setStatus("RUNNING");
        order.setId(7L);
        order.setOrderNo("ORD-7");
        order.setStatus("DELIVERED");
        payment.setId(3L);
        payment.setOrderNo("ORD-7");
        payment.setExternalPaymentId(41L);
        payment.setPaymentNo("PAY-41");
        payment.setAmount(amount);
        payment.setCurrency("EUR");
        payment.setStatus("SUCCESS");
    }

    private void refund() {
        service.executeRefundPayment(saga, order, "return");
    }

    private void unchanged() {
        assertThat(order.getStatus()).isEqualTo("DELIVERED");
        assertThat(saga.getStatus()).isEqualTo("RUNNING");
        assertThat(saga.getCompletedAt()).isNull();
        verify(payments, never()).save(any());
        verifyNoInteractions(transactions, history, orders, instances);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "local", "foreign", "pending", "invalid", "duplicate"})
    void missingOrUnboundPaymentDoesNotCloseOrder(String scenario) {
        switch (scenario) {
            case "local" -> payment.setExternalPaymentId(null);
            case "invalid" -> payment.setExternalPaymentId(0L);
            case "foreign" -> payment.setOrderNo("OTHER");
            case "pending" -> payment.setStatus("REFUNDING");
        }
        when(payments.findByOrderNo("ORD-7")).thenReturn(switch (scenario) {
            case "missing" -> List.of();
            case "duplicate" -> List.of(payment, payment);
            default -> List.of(payment);
        });
        assertThatThrownBy(this::refund).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode().value()).isEqualTo(409));
        unchanged();
        verifyNoInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORDER_CANCEL", "ORDER_CHECKOUT", "ORDER_EXCHANGE"})
    void cannotDispatchReturnAgainstAnotherWorkflow(String type) {
        saga.setSagaType(type);
        assertThatThrownBy(this::refund).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(payments, logs, client, orders, transactions);
    }

    @Test
    void cannotUseAnotherOrdersReturnSaga() {
        saga.setOrderNo("ORD-8");
        assertThatThrownBy(this::refund).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(payments, logs, client, orders, transactions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "PENDING", "FAILED", "duplicate", "other", "wrongSequence"})
    void manualClosureRequiresExactlyOneSuccessfulRefund(String scenario) {
        var row = new SagaStepLog();
        row.setSequence("wrongSequence".equals(scenario) ? 1 : 2);
        row.setStatus("PENDING".equals(scenario) || "FAILED".equals(scenario) ? scenario : "SUCCESS");
        row.setStepName("other".equals(scenario) ? "CREATE_PAYMENT" : "REFUND_PAYMENT");
        when(logs.findBySagaInstanceIdOrderBySequenceAsc(31L)).thenReturn(switch (scenario) {
            case "missing" -> List.of();
            case "duplicate" -> List.of(row, row);
            default -> List.of(row);
        });
        assertThatThrownBy(() -> service.executeStepByName(saga, order, "return.Close"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(409));
        unchanged();
        verify(logs, never()).save(any());
        verifyNoInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REFUNDING", "PARTIAL_REFUNDED", "PENDING"})
    void anUnresolvedSplitBlocksTheEntireReturnBeforeIssuingAnotherRefund(String status) {
        var other = new Payment();
        other.setStatus(status);
        other.setOrderNo("ORD-7");
        other.setExternalPaymentId(42L);
        when(payments.findByOrderNo("ORD-7")).thenReturn(List.of(payment, other));
        assertThatThrownBy(this::refund).isInstanceOf(ResponseStatusException.class);
        unchanged();
        verifyNoInteractions(client);
    }

    @Test
    void uncertainOutcomeDoesNotCreateLocalSuccess() {
        when(payments.findByOrderNo("ORD-7")).thenReturn(List.of(payment));
        var failure = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        doThrow(failure).when(client).refundForReturn(41L, "PAY-41", "ORD-7", amount, "EUR", "return", 31L);
        assertThatThrownBy(this::refund).isSameAs(failure);
        unchanged();
        assertThat(payment.getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    void fullReturnRestocksOnlyMatchingReservationThenConfirmsRefundBeforeClosure() {
        List<SagaStepLog> receipts = new ArrayList<>();
        when(logs.save(any())).thenAnswer(inv -> {
            SagaStepLog row = inv.getArgument(0);
            if ("PENDING".equals(row.getStatus())) receipts.add(row);
            return row;
        });
        when(logs.findBySagaInstanceIdOrderBySequenceAsc(31L)).thenReturn(receipts);
        when(items.findByOrderId(7L)).thenReturn(List.of(new OrderItem()));
        when(payments.findByOrderNo("ORD-7")).thenReturn(List.of(payment));
        Reservation held = new Reservation();
        held.setOrderNo("ORD-7");
        held.setStatus("CONFIRMED");
        held.setQuantity(2);
        held.setSku("sku");
        held.setWarehouseCode("w");
        Reservation unrelated = new Reservation();
        unrelated.setOrderNo("OTHER");
        unrelated.setStatus("CONFIRMED");
        Stock stock = new Stock();
        stock.setSku("sku");
        stock.setWarehouseCode("w");
        stock.setAvailableQty(8);
        when(reservations.findAll()).thenReturn(List.of(unrelated, held));
        when(stocks.findAll()).thenReturn(List.of(stock));

        service.executeValidateReturn(saga, order, "return");

        assertThat(unrelated.getStatus()).isEqualTo("CONFIRMED");
        assertThat(held.getStatus()).isEqualTo("RETURNED");
        assertThat(stock.getAvailableQty()).isEqualTo(10);
        var flow = inOrder(stocks, client, payments, transactions, orders, history);
        flow.verify(stocks).save(stock);
        flow.verify(client).refundForReturn(41L, "PAY-41", "ORD-7", amount, "EUR", "return", 31L);
        flow.verify(payments).save(payment);
        flow.verify(transactions).save(argThat(tx -> "PAY-41-REFUND".equals(tx.getTxNo())
                && tx.getPaymentId().equals(3L) && "REFUND".equals(tx.getType())
                && "SUCCESS".equals(tx.getStatus()) && "EUR".equals(tx.getCurrency())
                && amount.equals(tx.getAmount())));
        flow.verify(orders).save(order);
        flow.verify(history).save(argThat(row -> row.getOrderId().equals(7L)
                && "DELIVERED".equals(row.getFromStatus()) && "RETURNED".equals(row.getToStatus())));
        assertThat(payment.getStatus()).isEqualTo("REFUNDED");
        assertThat(order.getStatus()).isEqualTo("RETURNED");
        assertThat(saga.getStatus()).isEqualTo("COMPLETED");
        assertThat(saga.getCompletedAt()).isNotNull();
        assertThat(receipts).extracting(SagaStepLog::getStepName)
                .containsExactly("VALIDATE_RETURN", "RELEASE_INVENTORY", "REFUND_PAYMENT", "CLOSE_ORDER");
        assertThat(receipts).allMatch(row -> "SUCCESS".equals(row.getStatus()) && row.getCompletedAt() != null);
    }
}
