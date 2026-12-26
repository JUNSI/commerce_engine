package com.deepcommerce.order.adapter.grpc;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.proto.order.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.math.BigDecimal;
import java.time.LocalDate;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

    private final OrderService orderService;
    private final OrderRepository orderRepository;

    @Override
    public void createDraft(CreateDraftRequest request,
                            StreamObserver<OrderResponse> responseObserver) {
        try {
            Order order = orderService.createOrder(
                    Long.valueOf(request.getCustomerId()),
                    BigDecimal.ZERO,
                    "CNY",
                    null,
                    null, null
            );
            if (!request.getChannel().isEmpty()) {
                order.setChannel(request.getChannel());
            }
            Order saved = orderRepository.save(order);
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create draft order", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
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
            java.util.Optional<Order> orderOpt = orderRepository.findByOrderNo(request.getOrderId());
            if (orderOpt.isPresent() && request.getOrderId().equals(orderOpt.get().getOrderNo())) {
                Order saved = orderService.confirmOrder(orderOpt.get().getId());
                responseObserver.onNext(toResponse(saved));
            } else {
                responseObserver.onError(io.grpc.Status.NOT_FOUND.asRuntimeException());
                return;
            }
            responseObserver.onCompleted();
        } catch (com.deepcommerce.platform.error.DcException failure) {
            var status = switch (failure.getErrorCode()) {
                case DETECTION_RISK_REJECT, DETECTION_RISK_REVIEW, INVALID_STATE_TRANSITION ->
                        io.grpc.Status.FAILED_PRECONDITION;
                case ORDER_NOT_FOUND -> io.grpc.Status.NOT_FOUND;
                case CONCURRENT_UPDATE -> io.grpc.Status.ABORTED;
                default -> failure.isRetryable() ? io.grpc.Status.UNAVAILABLE : io.grpc.Status.INTERNAL;
            };
            responseObserver.onError(status.withDescription(failure.getErrorCode().getCode()).asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(io.grpc.Status.INTERNAL.asRuntimeException());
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
