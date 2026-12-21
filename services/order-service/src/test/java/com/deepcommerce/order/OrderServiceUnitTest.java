package com.deepcommerce.order;

import com.deepcommerce.order.adapter.amqp.OrderEventPublisher;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.entity.OrderStatusEnum;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.service.OrderStateMachine;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import com.deepcommerce.order.infrastructure.grpc.RiskCheckClient;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceUnitTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderStateMachine stateMachine;
    @Mock private OrderEventPublisher eventPublisher;
    @Mock private RiskCheckClient riskCheckClient;
    @Mock private OrderSearchEventListener searchEventListener;

    @InjectMocks
    private OrderService orderService;

    void setupStateMachineMock() {
        doAnswer(inv -> {
            Order o = inv.getArgument(0);
            OrderStatusEnum status = inv.getArgument(1);
            o.setStatus(status.name());
            return null;
        }).when(stateMachine).transition(any(Order.class), any(OrderStatusEnum.class));
    }

    // ========== Create Order ==========

    @Test
    void shouldCreateOrderWithDraftStatus() {
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order order = orderService.createOrder(1L, new BigDecimal("100.00"), "CNY", Collections.emptyList());

        assertThat(order.getOrderNo()).isNotNull().hasSize(16);
        assertThat(order.getStatus()).isEqualTo("DRAFT");
        assertThat(order.getTotalAmount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(order.getDraftOrder()).isTrue();
        verify(eventPublisher).publishOrderCreated(any());
    }

    @Test
    void shouldCreateOrderWithItems() {
        when(orderRepository.save(any())).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(1L);
            return o;
        });

        OrderItem item = new OrderItem();
        item.setSkuId("SKU001");
        item.setQty(2);

        Order order = orderService.createOrder(1L, new BigDecimal("200.00"), "CNY", List.of(item));

        assertThat(order.getId()).isEqualTo(1L);
        verify(orderItemRepository).save(any(OrderItem.class));
    }

    // ========== Confirm Order ==========

    @Test
    void shouldConfirmOrderWhenRiskPass() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.DRAFT);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        mockRiskCheck("PASS", "LOW");

        Order result = orderService.confirmOrder(1L);

        verify(stateMachine).transition(order, OrderStatusEnum.CONFIRMED);
        assertThat(result.getDraftOrder()).isFalse();
        verify(eventPublisher).publishOrderConfirmed(any());
    }

    @Test
    void shouldCancelOrderWhenRiskReject() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.DRAFT);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        mockRiskCheck("REJECT", "FRAUD");

        assertThatThrownBy(() -> orderService.confirmOrder(1L))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("risk check");

        verify(stateMachine).transition(order, OrderStatusEnum.CANCELLED);
        verify(eventPublisher).publishOrderCancelled(any(), any());
    }

    // ========== State Transitions ==========

    @Test
    void shouldTransitionToPaidOnPaymentCompleted() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.CONFIRMED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.onPaymentCompleted(1L);

        verify(stateMachine).transition(order, OrderStatusEnum.PAID);
        verify(eventPublisher).publishOrderPaid(any());
        verify(searchEventListener).syncToElasticsearch(any());
        assertThat(result.getStatus()).isEqualTo("PAID");
    }

    @Test
    void shouldTransitionToAllocatedOnOmsAllocated() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.PAID);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.onOmsAllocated(1L);

        verify(stateMachine).transition(order, OrderStatusEnum.ALLOCATED);
        verify(eventPublisher).publishOrderAllocated(any());
        assertThat(result.getStatus()).isEqualTo("ALLOCATED");
    }

    @Test
    void shouldTransitionToShippedOnLogisticsShipped() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.ALLOCATED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.onLogisticsShipped(1L, "SF123456789");

        verify(stateMachine).transition(order, OrderStatusEnum.SHIPPED);
        verify(eventPublisher).publishOrderShipped(any(), eq("SF123456789"));
        assertThat(result.getStatus()).isEqualTo("SHIPPED");
    }

    @Test
    void shouldTransitionToDeliveredOnLogisticsDelivered() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.SHIPPED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.onLogisticsDelivered(1L);

        verify(stateMachine).transition(order, OrderStatusEnum.DELIVERED);
        verify(eventPublisher).publishOrderDelivered(any());
        assertThat(result.getStatus()).isEqualTo("DELIVERED");
    }

    // ========== Cancel Order ==========

    @Test
    void shouldCancelOrderInDraft() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.DRAFT);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.cancelOrder(1L, "Customer request");

        verify(stateMachine).transition(order, OrderStatusEnum.CANCELLED);
        verify(eventPublisher).publishOrderCancelled(any(), eq("Customer request"));
        assertThat(result.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldThrowWhenCancelTerminalOrder() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.COMPLETED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancelOrder(1L, "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("terminal");
    }

    // ========== ECOM Decision ==========

    @Test
    void shouldRejectOrderViaEcomDecision() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.CONFIRMED);
        order.setEcomManagerDecision("Pending");
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.ecomDecision(1L, "Rejected", "Price mismatch");

        verify(stateMachine).transition(order, OrderStatusEnum.CANCELLED);
        assertThat(result.getEcomManagerDecision()).isEqualTo("Rejected");
        assertThat(result.getEcomManagerComment()).isEqualTo("Price mismatch");
    }

    @Test
    void shouldThrowWhenEcomDecisionAlreadyMade() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.CONFIRMED);
        order.setEcomManagerDecision("Approved");
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.ecomDecision(1L, "Rejected", "test"))
                .isInstanceOf(DcException.class)
                .hasMessageContaining("already made");
    }

    // ========== Risk Decision ==========

    @Test
    void shouldPassRiskDecision() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.CONFIRMED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.setRiskDecision(1L, "PASS", "Manual review OK");

        assertThat(result.getRiskDecision()).isEqualTo("PASS");
        verify(eventPublisher).publishOrderRiskReleased(any());
    }

    @Test
    void shouldRejectViaRiskDecision() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.CONFIRMED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.setRiskDecision(1L, "REJECT", "Suspicious activity");

        verify(stateMachine).transition(order, OrderStatusEnum.CANCELLED);
        verify(eventPublisher).publishOrderCancelled(any(), any());
    }

    // ========== Actions ==========

    @Test
    void shouldApplyBlockPickingAction() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.PAID);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.applyActions(1L, List.of(Map.of("action", "blockPicking")));

        assertThat(result.getBlockPicking()).isTrue();
    }

    @Test
    void shouldHoldAndReleaseOrder() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.PAID);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order held = orderService.holdOrder(1L, "Stock shortage");
        assertThat(held.getBlockPicking()).isTrue();

        Order released = orderService.releaseHold(1L);
        assertThat(released.getBlockPicking()).isFalse();
    }

    // ========== Return Flow ==========

    @Test
    void shouldCreateReturnAndAudit() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.DELIVERED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order returned = orderService.createReturn(1L, List.of());
        assertThat(returned.getReturnNumber()).startsWith("RET");
        assertThat(returned.getStatus()).isEqualTo("RETURNING");

        Order audited = orderService.auditReturn(1L, "approved");
        assertThat(audited.getStatus()).isEqualTo("RETURNED");
    }

    @Test
    void invalidReturnDecisionsNeverAdvanceTheOrder() {
        for (String decision : new String[] {null, "", " ", "unknown"}) {
            assertThatThrownBy(() -> orderService.auditReturn(1L, decision))
                    .isInstanceOfSatisfying(DcException.class, error -> assertThat(error.getErrorCode())
                            .isEqualTo(com.deepcommerce.platform.error.DcErrorCode.INVALID_REQUEST));
        }
        verifyNoInteractions(orderRepository, stateMachine, eventPublisher);
    }

    @Test
    void shouldResetReturnToCompleted() {
        setupStateMachineMock();
        Order order = createOrderWithStatus(1L, OrderStatusEnum.RETURNED);
        order.setReturnNumber("RET001");
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.resetReturn(1L);

        assertThat(result.getReturnNumber()).isNull();
        assertThat(result.getStatus()).isEqualTo("COMPLETED");
    }

    // ========== Replacement ==========

    @Test
    void shouldCheckReplacementEligibility() {
        Order order = createOrderWithStatus(1L, OrderStatusEnum.DELIVERED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        Map<String, Object> result = orderService.checkReplacementEligible(1L);

        assertThat(result.get("eligible")).isEqualTo(true);
    }

    @Test
    void shouldCreateReplacementOrder() {
        Order original = createOrderWithStatus(1L, OrderStatusEnum.DELIVERED);
        original.setOrderNo("ORD001");
        original.setCurrency("CNY");
        when(orderRepository.findById(1L)).thenReturn(Optional.of(original));
        when(orderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Order replacement = orderService.createReplacement(1L, List.of());

        assertThat(replacement.getStatus()).isEqualTo("DRAFT");
        assertThat(replacement.getPreviousOrderNumber()).isEqualTo("ORD001");
        assertThat(replacement.getTotalAmount()).isEqualTo(BigDecimal.ZERO);
    }

    // ========== Helpers ==========

    private Order createOrderWithStatus(Long id, OrderStatusEnum status) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo("ORD" + id);
        order.setStatus(status.name());
        order.setCustomerId(1L);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setCurrency("CNY");
        return order;
    }

    private void mockRiskCheck(String decision, String reason) {
        com.deepcommerce.detection.v1.Detection.RiskCheckResponse resp =
                com.deepcommerce.detection.v1.Detection.RiskCheckResponse.newBuilder()
                        .setDecision(decision)
                        .setRiskScore(decision.equals("PASS") ? 10 : 90)
                        .addReasons(reason)
                        .build();
        when(riskCheckClient.checkRisk(any(), any(), any())).thenReturn(resp);
    }
}
