package com.deepcommerce.order;

import com.deepcommerce.order.adapter.grpc.OrderGrpcService;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.proto.order.*;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderGrpcActionTest {
    @Mock OrderRepository repository;
    @Mock OrderService service;
    @Mock OrderCheckoutForwarder checkout;
    @Mock StreamObserver<OrderResponse> response;

    @Test
    void cutoverDeniesActionsBeforeLookup() {
        when(checkout.enabled()).thenReturn(true);
        var endpoint = new OrderGrpcService(service, repository, checkout);
        endpoint.confirm(ConfirmRequest.newBuilder().setOrderId("same").build(), response);
        endpoint.cancelDraft(CancelDraftRequest.newBuilder().setOrderId("same").build(), response);
        endpoint.updateOrder(UpdateOrderRequest.newBuilder().setOrderId("same").build(), response);
        endpoint.setRiskState(SetRiskStateRequest.newBuilder().setOrderId("same").build(), response);
        endpoint.setEcomDecision(SetEcomDecisionRequest.newBuilder().setOrderId("same").build(), response);
        verify(response, times(5)).onError(argThat(error ->
                Status.fromThrowable(error).getCode() == Status.Code.PERMISSION_DENIED));
        verifyNoMoreInteractions(response);
        verifyNoInteractions(repository, service);
    }
}
