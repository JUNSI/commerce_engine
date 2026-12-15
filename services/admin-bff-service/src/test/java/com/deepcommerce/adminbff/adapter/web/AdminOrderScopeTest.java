package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.application.SagaService;
import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminOrderScopeTest {
    @Mock OrderRepository orders;
    @Mock OrderItemRepository items;
    @Mock OrderStatusHistoryRepository history;
    @Mock SagaInstanceRepository sagas;
    @Mock SagaService sagaService;
    @Mock OrderStateMachine transitions;
    @Mock AuditService audit;
    @Mock MessageSource messages;
    @Spy DataPermissionService permissions = new DataPermissionService();
    @InjectMocks AdminController controller;

    @BeforeEach
    void authenticate() {
        UserContext.set(UserContext.builder().userId("operator").channelScope(Set.of("WEB")).build());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    private OrderEntity row(long id, String channel) {
        var order = new OrderEntity();
        order.setId(id);
        order.setStatus("DRAFT");
        order.setChannel(channel);
        when(orders.findById(id)).thenReturn(Optional.of(order));
        return order;
    }

    @ParameterizedTest
    @ValueSource(strings = {"detail", "confirm", "cancel", "pay", "risk"})
    void foreignRowLooksMissingBeforeAnySideEffect(String action) {
        var foreign = row(1L, "RETAIL");
        assertThatThrownBy(() -> {
            switch (action) {
                case "detail" -> controller.getOrder(1L);
                case "confirm" -> controller.confirmOrder(1L);
                case "cancel" -> controller.cancelOrder(1L, Map.of());
                case "pay" -> controller.payOrder(1L);
                case "risk" -> controller.riskDecision(1L, Map.of("decision", "APPROVE"));
                default -> throw new AssertionError(action);
            }
        }).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(foreign.getRiskDecision()).isNull();
        assertThat(foreign.getStatus()).isEqualTo("DRAFT");
        verify(orders, never()).save(any());
        verifyNoInteractions(items, history, transitions, audit, sagas, sagaService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mixedBatchIsRejectedBeforeChangingFirstRow(boolean confirm) {
        var first = row(1L, "WEB");
        row(2L, "RETAIL");
        assertThatThrownBy(() -> {
            if (confirm) controller.batchConfirmOrders(List.of(1L, 2L));
            else controller.batchCancelOrders(Map.of("ids", List.of(1, 2)));
        }).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(first.getStatus()).isEqualTo("DRAFT");
        verifyNoInteractions(transitions, history, audit);
        verify(orders, never()).save(any());
    }

    @Test
    void missingScopeAndUnassignedOrdersAreDenied() {
        row(1L, null);
        row(2L, "WEB");
        assertThatThrownBy(() -> controller.getOrder(1L)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        UserContext.clear();
        assertThatThrownBy(() -> controller.payOrder(2L)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(items, history, transitions, audit);
    }

    @Test
    void createCannotSelectAnUnassignedChannel() {
        assertThatThrownBy(() -> controller.createOrder(Map.of("channel", "RETAIL", "customerId", 1)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(orders, items, history, audit);
    }

    @Test
    void visibleOrderCanBeReadAndConfirmed() {
        var first = row(1L, "WEB");
        assertThat(controller.getOrder(1L).getData().id()).isEqualTo(1L);
        when(transitions.canTransition("DRAFT", "CONFIRMED")).thenReturn(true);
        when(orders.save(first)).thenReturn(first);
        var result = controller.batchConfirmOrders(List.of(1L));
        assertThat(result.getData()).extracting(AdminController.OrderDto::status).containsExactly("CONFIRMED");
        verify(history).save(any());
        verify(audit).recordAction("ORDER", "1", "STATUS_CHANGE", "operator", "SUCCESS", "DRAFT", "CONFIRMED");
    }
}
