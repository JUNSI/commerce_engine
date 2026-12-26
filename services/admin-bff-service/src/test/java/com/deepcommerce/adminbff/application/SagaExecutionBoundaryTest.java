package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SagaExecutionBoundaryTest {
    @Mock SagaDefinitionRepository definitions;
    @Mock SagaInstanceRepository instances;
    @Mock SagaStepLogRepository logs;
    @Mock com.deepcommerce.adminbff.domain.order.OrderStateMachine transitions;
    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;
    @InjectMocks SagaService service;
    private final SagaInstance saga = new SagaInstance();
    private final OrderEntity order = new OrderEntity();

    @BeforeEach
    void setup() {
        saga.setId(31L);
        saga.setStatus("RUNNING");
        saga.setCurrentStep("prior");
        saga.setCurrentStepIndex(0);
        saga.setSagaType("ORDER_CHECKOUT");
        order.setOrderNo("ORD-31");
    }

    private void definition(String yaml) {
        var def = new SagaDefinition();
        def.setYamlContent(yaml);
        when(definitions.findBySagaType(saga.getSagaType())).thenReturn(Optional.of(def));
    }

    private void blocked(Runnable action) {
        var failure = assertThrows(ResponseStatusException.class, action::run);
        assertThat(failure.getStatusCode().value()).isEqualTo(409);
        assertThat(saga.getCurrentStep()).isEqualTo("prior");
        assertThat(saga.getStatus()).isEqualTo("RUNNING");
        assertThat(saga.getCurrentStepIndex()).isZero();
        assertThat(saga.getCompletedAt()).isNull();
        verifyNoInteractions(logs, instances, orders, payments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORDER_CHECKOUT", "ORDER_CANCEL", "ORDER_RETURN", "ORDER_EXCHANGE"})
    void unknownExecutorCannotSkipToCompletion(String type) {
        saga.setSagaType(type);
        definition("steps: [{name: prior}, {name: UnsupportedCommand}]");
        blocked(() -> {
            switch (type) {
                case "ORDER_CHECKOUT" -> service.advanceSaga(saga, order, 1);
                case "ORDER_CANCEL" -> service.advanceCancelSaga(saga, order, "cancel", 1);
                case "ORDER_RETURN" -> service.advanceReturnSaga(saga, order, "return", 1);
                case "ORDER_EXCHANGE" -> service.advanceExchangeSaga(saga, order, "exchange", 1);
                default -> throw new AssertionError(type);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"CreateCart", "create_order", "CreateDraftOrder", "AddressReachability",
            "logistics.AddressCheck", "HandoffToOms", "publish(order.handoff.request)", "NOTIFY_OMS", "unknown"})
    void noSyntheticReceiptsForUnimplementedOperations(String step) {
        blocked(() -> service.executeStepByName(saga, order, step));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "steps: []", "steps: [invalid]", "steps: [invalid, {name: WAIT_CALLBACK}]", "steps: [{name: ' '}]",
            "steps: [{notes: missing}]", "steps: [", "steps: [{name: 42}]"})
    void brokenDefinitionCannotDefaultToCheckout(String yaml) {
        definition(yaml);
        blocked(() -> service.advanceSaga(saga, order, 1));
    }

    @Test
    void unknownFlowDoesNotExecuteCheckout() {
        saga.setSagaType("OTHER");
        blocked(() -> service.advanceSaga(saga, order, 1));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 2, Integer.MAX_VALUE})
    void invalidIndexCannotCompleteTheFlow(int index) {
        definition("steps: [{name: WAIT_CALLBACK}]");
        blocked(() -> service.advanceSaga(saga, order, index));
    }

    @ParameterizedTest
    @ValueSource(strings = {"WAIT_CALLBACK", "AwaitPaymentCallback", "payment.callback"})
    void callbackRemainsPendingWithoutExternalReceipt(String name) {
        definition("steps: [{name: prior}, {name: " + name + "}]");
        service.advanceSaga(saga, order, 1);
        assertThat(saga.getStatus()).isEqualTo("WAITING_CALLBACK");
        assertThat(saga.getCurrentStep()).isEqualTo(name);
        assertThat(saga.getCurrentStepIndex()).isEqualTo(1);
        assertThat(saga.getCompletedAt()).isNull();
        var capture = ArgumentCaptor.forClass(SagaStepLog.class);
        verify(logs).save(capture.capture());
        assertThat(capture.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(capture.getValue().getCompletedAt()).isNull();
        verifyNoMoreInteractions(logs);
        verifyNoInteractions(orders, payments);
    }

    @Test
    void pendingCallbackCannotBeAdvancedByIndex() {
        definition("steps: [{name: WAIT_CALLBACK}]");
        saga.setStatus("WAITING_CALLBACK");
        assertThrows(ResponseStatusException.class, () -> service.advanceSaga(saga, order, 1));
        assertThat(saga.getStatus()).isEqualTo("WAITING_CALLBACK");
        assertThrows(ResponseStatusException.class, () -> service.executeStepByName(saga, order, "WAIT_CALLBACK"));
        verifyNoInteractions(logs, instances);
    }

    @Test
    void completionRequiresMatchingFinalReceipt() {
        definition("steps: [{name: CLOSE_ORDER}]");
        var receipt = new SagaStepLog();
        receipt.setSequence(0);
        receipt.setStepName("CLOSE_ORDER");
        receipt.setStatus("PENDING");
        when(logs.findBySagaInstanceIdOrderBySequenceAsc(31L)).thenReturn(java.util.List.of(receipt));
        assertThrows(ResponseStatusException.class, () -> service.advanceSaga(saga, order, 1));
        receipt.setStatus("SUCCESS");
        receipt.setStepName("OTHER");
        assertThrows(ResponseStatusException.class, () -> service.advanceSaga(saga, order, 1));
        verifyNoInteractions(instances);
        receipt.setStepName("CLOSE_ORDER");
        service.advanceSaga(saga, order, 1);
        assertThat(saga.getStatus()).isEqualTo("COMPLETED");
        assertThat(saga.getCompletedAt()).isNotNull();
        verify(instances).save(saga);
    }

    @Test
    void displayAndExecutionUseTheSameConfiguredSteps() {
        definition("steps: [{name: WAIT_CALLBACK, notes: Await, type: async}]");
        assertThat(service.getSagaDefinition()).containsExactly(
                new SagaService.SagaStepDef("WAIT_CALLBACK", "Await", "ASYNC"));
        service.advanceSaga(saga, order, 0);
        assertThat(saga.getCurrentStep()).isEqualTo("WAIT_CALLBACK");
        assertThat(saga.getStatus()).isEqualTo("WAITING_CALLBACK");
    }

    @Test
    void rejectedConfirmationDoesNotCreateSuccessHistory() {
        order.setStatus("CANCELLED");
        blocked(() -> service.executeStepByName(saga, order, "ConfirmOrder"));
        assertThat(order.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void disabledDefinitionDoesNotFallBackToDefault() {
        var disabled = new SagaDefinition();
        disabled.setActive(false);
        when(definitions.findBySagaType("ORDER_CHECKOUT")).thenReturn(Optional.of(disabled));
        blocked(() -> service.advanceSaga(saga, order, 4));
    }

    @ParameterizedTest
    @ValueSource(strings = {"type: ORDER_CANCEL\nsteps: [{name: WAIT_CALLBACK}]",
            "steps: [{name: WAIT_CALLBACK, on_result: {done: null}}]"})
    void mismatchedOrMalformedDefinitionCannotExecute(String yaml) {
        definition(yaml);
        blocked(() -> service.advanceSaga(saga, order, 0));
    }

    @Test
    void conflictingFinalReceiptsAreNotProofOfCompletion() {
        definition("steps: [{name: CLOSE_ORDER}]");
        var receipt = new SagaStepLog();
        receipt.setSequence(0);
        receipt.setStepName("CLOSE_ORDER");
        receipt.setStatus("SUCCESS");
        var pending = new SagaStepLog();
        pending.setSequence(0);
        pending.setStepName("CLOSE_ORDER");
        pending.setStatus("PENDING");
        when(logs.findBySagaInstanceIdOrderBySequenceAsc(31L)).thenReturn(java.util.List.of(receipt, pending));
        assertThrows(ResponseStatusException.class, () -> service.advanceSaga(saga, order, 1));
        assertThat(saga.getCompletedAt()).isNull();
        verifyNoInteractions(instances);
    }
}
