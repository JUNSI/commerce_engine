package com.deepcommerce.order.adapter.grpc;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.proto.order.*;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@GrpcService(interceptors = CheckoutGrpcMetadata.class)
@RequiredArgsConstructor
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final OrderCheckoutForwarder checkout;

    @Override
    public void createDraft(CreateDraftRequest request,
                            StreamObserver<OrderResponse> responseObserver) {
        if (checkout.enabled()) {
            forwardDraft(request, responseObserver);
            return;
        }
        try {
            Order saved = orderService.createOrder(
                    Long.valueOf(request.getCustomerId()),
                    BigDecimal.ZERO,
                    "CNY",
                    request.getChannel(),
                    null
            );
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create draft order", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private void forwardDraft(CreateDraftRequest request, StreamObserver<OrderResponse> response) {
        var body = new LinkedHashMap<String, Object>();
        body.put("draft", request.getDraft());
        if (!request.getCartId().isBlank()) body.put("cartId", request.getCartId());
        if (!request.getCustomerId().isBlank()) body.put("customerId", request.getCustomerId());
        if (!request.getShippingAddress().isBlank()) body.put("shippingAddress", Map.of("detail", request.getShippingAddress()));
        var result = checkout.create(CheckoutGrpcMetadata.AUTHORIZATION.get(), CheckoutGrpcMetadata.IDEMPOTENCY_KEY.get(),
                request.getChannel(), body);
        if (result.status() != 201) {
            var status = switch (result.status()) {
                case 400 -> Status.INVALID_ARGUMENT;
                case 401 -> Status.UNAUTHENTICATED;
                case 403 -> Status.PERMISSION_DENIED;
                case 409, 422 -> Status.FAILED_PRECONDITION;
                default -> Status.UNAVAILABLE;
            };
            response.onError(status.withDescription(result.body().path("code").asText()).asRuntimeException());
            return;
        }
        var order = result.body().path("data");
        String number = order.path("orderNo").asText();
        if (number.isBlank() || !order.path("totalAmount").isNumber()) {
            response.onError(Status.UNAVAILABLE.asRuntimeException());
            return;
        }
        response.onNext(OrderResponse.newBuilder().setOrderId(number).setOrderNumber(number)
                .setStatus(order.path("status").asText()).setChannel(order.path("channel").asText())
                .setCustomerId(order.path("customerId").asText())
                .setTotalAmount(order.path("totalAmount").decimalValue().setScale(2).toPlainString())
                .setCurrency(order.path("currency").asText()).build());
        response.onCompleted();
    }

    @Override
    public void getOrder(GetOrderRequest request,
                         StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            responseObserver.onNext(toResponse(order));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void confirm(ConfirmRequest request,
                        StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            Order saved = orderService.confirmOrder(order.getId());
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to confirm order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void cancelDraft(CancelDraftRequest request,
                            StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            Order saved = orderService.cancelOrder(order.getId(), "gRPC cancel draft");
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to cancel draft {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void setRiskState(SetRiskStateRequest request,
                             StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            Order saved = orderService.setRiskDecision(order.getId(), request.getDecision(), request.getReason());
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to set risk state for {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateOrder(UpdateOrderRequest request,
                            StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            if (!request.getRequestedDeliveryDate().isEmpty()) {
                order.setRequestedDeliveryDate(LocalDate.parse(request.getRequestedDeliveryDate()));
            }
            Order saved = orderRepository.save(order);
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void listOrders(ListOrdersRequest request,
                           StreamObserver<ListOrdersResponse> responseObserver) {
        try {
            org.springframework.data.domain.Pageable pageable =
                    org.springframework.data.domain.PageRequest.of(
                            Math.max(request.getPage(), 0),
                            request.getSize() > 0 ? request.getSize() : 20);
            org.springframework.data.domain.Page<Order> page;
            if (request.getCustomerId() != null && !request.getCustomerId().isEmpty()) {
                if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                    page = orderRepository.findByCustomerIdAndStatus(
                            Long.valueOf(request.getCustomerId()), request.getStatus(), pageable);
                } else {
                    page = orderRepository.findByCustomerId(Long.valueOf(request.getCustomerId()), pageable);
                }
            } else {
                page = orderService.listOrders(pageable, request.getStatus());
            }
            ListOrdersResponse.Builder builder = ListOrdersResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            for (Order order : page.getContent()) {
                builder.addOrders(toResponse(order));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list orders", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void setEcomDecision(SetEcomDecisionRequest request,
                                StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderRepository.findByOrderNo(request.getOrderId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getOrderId()));
            Order saved = orderService.ecomDecision(order.getId(), request.getDecision(), request.getComment());
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to set ECOM decision for {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private OrderResponse toResponse(Order order) {
        OrderResponse.Builder builder = OrderResponse.newBuilder()
                .setOrderId(order.getOrderNo())
                .setOrderNumber(order.getOrderNo())
                .setStatus(order.getStatus())
                .setChannel(order.getChannel() != null ? order.getChannel() : "")
                .setCustomerId(order.getCustomerId() != null ? order.getCustomerId().toString() : "")
                .setTotalAmount(order.getTotalAmount() != null ? order.getTotalAmount().toPlainString() : "")
                .setCurrency(order.getCurrency() != null ? order.getCurrency() : "");
        if (order.getCreatedAt() != null) {
            builder.setCreatedAt(order.getCreatedAt().toString());
        }
        return builder.build();
    }
}
