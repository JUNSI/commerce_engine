package com.deepcommerce.order;

import com.deepcommerce.order.adapter.grpc.OrderGrpcService;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.proto.order.ListOrdersRequest;
import com.deepcommerce.proto.order.ListOrdersResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderGrpcListTest {
    @Mock OrderRepository repository;
    @Mock OrderService service;
    @Mock OrderCheckoutForwarder checkout;
    @Mock StreamObserver<ListOrdersResponse> response;

    @Test
    void checkoutCannotReadLegacyPagesWithOrWithoutCustomerSelectors() {
        when(checkout.enabled()).thenReturn(true);
        var endpoint = new OrderGrpcService(service, repository, checkout);
        var customer = ListOrdersRequest.newBuilder().setCustomerId("1").build();
        endpoint.listOrders(ListOrdersRequest.getDefaultInstance(), response);
        endpoint.listOrders(customer, response);
        endpoint.listOrders(customer.toBuilder().setStatus("DRAFT").build(), response);
        verify(response, times(3)).onError(argThat(error ->
                Status.fromThrowable(error).getCode() == Status.Code.PERMISSION_DENIED));
        verifyNoMoreInteractions(response);
        verifyNoInteractions(repository, service);
    }

    @Test
    void originalCustomerPagingIsPreservedWithCutoverDisabled() {
        var page = PageRequest.of(2, 5);
        when(repository.findByCustomerIdAndStatus(1L, "DRAFT", page)).thenReturn(Page.empty(page));
        var request = ListOrdersRequest.newBuilder().setCustomerId("1").setStatus("DRAFT")
                .setPage(2).setSize(5).build();
        new OrderGrpcService(service, repository, checkout).listOrders(request, response);
        verify(response).onNext(ListOrdersResponse.newBuilder().setPage(2).setSize(5).build());
        verify(response).onCompleted();
        verifyNoMoreInteractions(response);
        verifyNoInteractions(service);
    }
}
