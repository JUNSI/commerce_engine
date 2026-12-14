package com.deepcommerce.saga;

import com.deepcommerce.order.adapter.grpc.CheckoutGrpcMetadata;
import com.deepcommerce.order.adapter.grpc.OrderGrpcService;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import com.deepcommerce.saga.application.PlaceOrderSagaDefinition;
import com.deepcommerce.saga.application.SagaCompensator;
import com.deepcommerce.saga.application.SagaStepExecutor;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import com.deepcommerce.saga.infrastructure.grpc.SagaGrpcClients;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SagaOrderCutoverTest {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderService service = mock(OrderService.class);
    private final SagaStepRepository steps = mock(SagaStepRepository.class);
    private final SagaGrpcClients clients = mock(SagaGrpcClients.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final SagaCompensator compensator = new SagaCompensator(steps, clients, mapper);
    private final SagaInstance instance = new SagaInstance();
    private final SagaStep step = new PlaceOrderSagaDefinition().buildSteps(Map.of()).get(0);
    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void connect() throws Exception {
        var env = new MockEnvironment().withProperty("ce.order.checkout-cutover.enabled", "true");
        var endpoint = new OrderGrpcService(service, orders, new OrderCheckoutForwarder(env, mapper));
        server = NettyServerBuilder.forAddress(new InetSocketAddress("127.0.0.1", 0))
                .addService(ServerInterceptors.intercept(endpoint, new CheckoutGrpcMetadata())).build().start();
        channel = ManagedChannelBuilder.forAddress("127.0.0.1", server.getPort()).usePlaintext().build();
        when(clients.order()).thenReturn(OrderServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS));
        instance.setId(7L);
        instance.setSagaKey("place_order-fixture");
        instance.setPayload("{\"orderNo\":\"same-number\",\"tenantId\":\"claimed\"}");
        instance.setStatus("IN_PROGRESS");
        instance.setDryRun(false);
        when(steps.findBySagaInstanceIdOrderByStepOrderAsc(7L)).thenReturn(List.of(step));
    }

    @AfterEach
    void disconnect() throws Exception {
        if (channel != null) channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        if (server != null) server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        verifyNoInteractions(orders, service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Confirm", "confirmOrder", "CancelDraft", "cancelOrder"})
    void unscopedActionCannotAdvance(String action) {
        step.setActionType(action);
        var executor = new SagaStepExecutor(steps, mock(SagaInstanceRepository.class),
                mock(RabbitTemplate.class), clients, compensator, mapper);
        assertThatThrownBy(() -> executor.executeNextStep(instance))
                .isInstanceOfSatisfying(StatusRuntimeException.class, error ->
                        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
        assertThat(step.getStatus()).isEqualTo("FAILED");
        assertThat(instance.getCurrentStep()).isZero();
        assertThat(instance.getStatus()).isEqualTo("COMPENSATING");
    }

    @Test
    void rejectedCancellationIsNotCompensated() {
        step.setCompensateAction("cancelOrder");
        step.setStatus("SUCCESS");
        compensator.compensate(instance, null);
        assertThat(step.getErrorMsg()).contains("PERMISSION_DENIED");
        assertFailedCompensation();
    }

    @Test
    void dryRunCompensationNeverCallsTheOrderClient() {
        instance.setDryRun(true);
        step.setStatus("SUCCESS");
        step.setCompensateAction("cancelOrder");
        compensator.compensate(instance, null);
        assertThat(step.getStatus()).isEqualTo("COMPENSATED");
        assertThat(instance.getStatus()).isEqualTo("COMPENSATED");
        verifyNoInteractions(clients);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CancelDraft", "cancelReplacementOrder", "rollbackUnknown"})
    void unsupportedCompensationCannotReportSuccessOrCancelAnotherOrder(String action) {
        assertThat(step.getCompensateAction()).isEqualTo("CancelDraft");
        step.setCompensateAction(action);
        step.setStatus("SUCCESS");
        compensator.compensate(instance, null);
        assertFailedCompensation();
        verifyNoInteractions(clients);
    }

    private void assertFailedCompensation() {
        assertThat(step.getStatus()).isEqualTo("COMPENSATION_FAILED");
        assertThat(step.getCompensated()).isFalse();
        assertThat(instance.getStatus()).isEqualTo("FAILED");
        verify(steps).save(step);
    }
}
