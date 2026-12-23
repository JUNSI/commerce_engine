package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.SagaOrchestratorClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The checkout saga start must resolve orders owned by the Commerce Runtime (not only the
 * legacy admin order table) and surface orchestrator unavailability as 503, never a misleading 404.
 */
class SagaServiceStartOrderSagaTest {

    private SagaInstanceRepository sagaInstanceRepository;
    private OrderRepository orderRepository;
    private SagaOrchestratorClient sagaOrchestratorClient;
    private OrderServiceClient orderServiceClient;
    private SagaService sagaService;

    @BeforeEach
    void setUp() {
        sagaInstanceRepository = mock(SagaInstanceRepository.class);
        orderRepository = mock(OrderRepository.class);
        sagaOrchestratorClient = mock(SagaOrchestratorClient.class);
        orderServiceClient = mock(OrderServiceClient.class);
        sagaService = new SagaService(
                sagaInstanceRepository,
                mock(SagaStepLogRepository.class),
                orderRepository,
                mock(OrderItemRepository.class),
                mock(OrderStatusHistoryRepository.class),
                mock(PaymentRepository.class),
                mock(PaymentTransactionRepository.class),
                mock(StockRepository.class),
                mock(ReservationRepository.class),
                mock(DetectionService.class),
                mock(ComplianceService.class),
                mock(OrderStateMachine.class),
                mock(SagaDefinitionRepository.class),
                sagaOrchestratorClient,
                mock(PaymentServiceClient.class),
                orderServiceClient);
        when(sagaInstanceRepository.findByOrderNoAndStatusIn(anyString(), anyList())).thenReturn(Optional.empty());
        when(sagaInstanceRepository.save(any(SagaInstance.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void resolvesRuntimeOrderWhenLegacyTableHasNoRow() {
        when(orderRepository.findById(42L)).thenReturn(Optional.empty());
        when(orderServiceClient.getOrder(42L)).thenReturn(Map.of("data", Map.of("orderNo", "ORD-RUNTIME-1")));
        when(sagaOrchestratorClient.startSaga(eq("place-order"), any()))
                .thenReturn(Mono.just(Map.of("sagaId", "saga-1", "status", "RUNNING")));

        SagaInstance saga = sagaService.startOrderSaga(42L);

        assertThat(saga.getOrderNo()).isEqualTo("ORD-RUNTIME-1");
        assertThat(saga.getOrchestratorSagaId()).isEqualTo("saga-1");
        verify(sagaOrchestratorClient).startSaga(eq("place-order"), eq(Map.of("orderId", 42L, "orderNo", "ORD-RUNTIME-1")));
    }

    @Test
    void orchestratorUnavailableMapsToServiceUnavailable() {
        when(orderRepository.findById(42L)).thenReturn(Optional.empty());
        when(orderServiceClient.getOrder(42L)).thenReturn(Map.of("data", Map.of("orderNo", "ORD-RUNTIME-1")));
        when(sagaOrchestratorClient.startSaga(eq("place-order"), any()))
                .thenThrow(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> sagaService.startOrderSaga(42L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode().value()).isEqualTo(503));
    }

    @Test
    void missingOrderEverywhereStillReturnsNotFound() {
        when(orderRepository.findById(42L)).thenReturn(Optional.empty());
        when(orderServiceClient.getOrder(42L)).thenReturn(null);

        assertThatThrownBy(() -> sagaService.startOrderSaga(42L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode().value()).isEqualTo(404));
    }
}
