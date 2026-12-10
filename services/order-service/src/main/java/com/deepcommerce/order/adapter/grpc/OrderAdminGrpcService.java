package com.deepcommerce.order.adapter.grpc;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.entity.OrderStatusHistory;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.repository.OrderStatusHistoryRepository;
import com.deepcommerce.proto.order.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class OrderAdminGrpcService extends OrderAdminServiceGrpc.OrderAdminServiceImplBase {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final OrderService orderService;

    @Override
    public void listOrdersAdmin(ListOrdersAdminRequest request,
                                StreamObserver<ListOrdersAdminResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    Math.max(request.getPage(), 0),
                    request.getSize() > 0 ? request.getSize() : 20);
            Page<Order> page;

            if (request.getOrderNo() != null && !request.getOrderNo().isEmpty()) {
                java.util.Optional<Order> opt = orderRepository.findByOrderNo(request.getOrderNo());
                List<Order> list = opt.map(List::of).orElse(List.of());
                page = new org.springframework.data.domain.PageImpl<>(list, pageable, list.size());
            } else if (request.getCustomerId() != null && !request.getCustomerId().isEmpty()) {
                Long customerId = Long.valueOf(request.getCustomerId());
                if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                    page = orderRepository.findByCustomerIdAndStatus(customerId, request.getStatus(), pageable);
                } else {
                    page = orderRepository.findByCustomerId(customerId, pageable);
                }
            } else if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                page = orderRepository.findByStatus(request.getStatus(), pageable);
            } else {
                page = orderRepository.findAll(pageable);
            }

            ListOrdersAdminResponse.Builder builder = ListOrdersAdminResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            for (Order order : page.getContent()) {
                builder.addOrders(toAdminResponse(order));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list orders admin", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getOrderAdmin(GetOrderAdminRequest request,
                              StreamObserver<OrderAdminDetail> responseObserver) {
        try {
            Order order = orderRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getId()));

            List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
            List<OrderStatusHistory> history = orderStatusHistoryRepository.findByOrderIdOrderByCreatedAtDesc(order.getId());

            OrderAdminDetail.Builder builder = OrderAdminDetail.newBuilder()
                    .setId(order.getId() != null ? order.getId() : 0L)
                    .setOrderNo(order.getOrderNo() != null ? order.getOrderNo() : "")
                    .setStatus(order.getStatus() != null ? order.getStatus() : "")
                    .setCustomerId(order.getCustomerId() != null ? order.getCustomerId() : 0L)
                    .setTotalAmount(order.getTotalAmount() != null ? order.getTotalAmount().toPlainString() : "")
                    .setCurrency(order.getCurrency() != null ? order.getCurrency() : "")
                    .setChannel(order.getChannel() != null ? order.getChannel() : "")
                    .setRiskDecision(order.getRiskDecision() != null ? order.getRiskDecision() : "")
                    .setRiskReason(order.getRiskReviewer() != null ? order.getRiskReviewer() : "")
                    .setEcomDecision(order.getEcomManagerDecision() != null ? order.getEcomManagerDecision() : "")
                    .setEcomComment(order.getEcomManagerComment() != null ? order.getEcomManagerComment() : "")
                    .setCancelReason("");
            if (order.getCreatedAt() != null) {
                builder.setCreatedAt(order.getCreatedAt().toString());
            }
            if (order.getUpdatedAt() != null) {
                builder.setUpdatedAt(order.getUpdatedAt().toString());
            }
            for (OrderItem item : items) {
                builder.addItems(toAdminItem(item));
            }
            for (OrderStatusHistory h : history) {
                builder.addHistory(toAdminStatusHistory(h));
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get order admin {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getOrderItems(GetOrderItemsRequest request,
                              StreamObserver<GetOrderItemsResponse> responseObserver) {
        try {
            List<OrderItem> items = orderItemRepository.findByOrderId(request.getOrderId());
            GetOrderItemsResponse.Builder builder = GetOrderItemsResponse.newBuilder();
            for (OrderItem item : items) {
                builder.addItems(toAdminItem(item));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get order items for {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getOrderStatusHistory(GetOrderStatusHistoryRequest request,
                                      StreamObserver<GetOrderStatusHistoryResponse> responseObserver) {
        try {
            List<OrderStatusHistory> history = orderStatusHistoryRepository.findByOrderIdOrderByCreatedAtDesc(request.getOrderId());
            GetOrderStatusHistoryResponse.Builder builder = GetOrderStatusHistoryResponse.newBuilder();
            for (OrderStatusHistory h : history) {
                builder.addHistory(toAdminStatusHistory(h));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get order status history for {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateOrderAdmin(UpdateOrderAdminRequest request,
                                 StreamObserver<OrderAdminResponse> responseObserver) {
        try {
            Order order = orderRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getId()));
            if (request.getRequestedDeliveryDate() != null && !request.getRequestedDeliveryDate().isEmpty()) {
                order.setRequestedDeliveryDate(java.time.LocalDate.parse(request.getRequestedDeliveryDate()));
            }
            Order saved = orderRepository.save(order);
            responseObserver.onNext(toAdminResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update order admin {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void cancelOrderAdmin(CancelOrderAdminRequest request,
                                 StreamObserver<OrderAdminResponse> responseObserver) {
        try {
            Order order = orderRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getId()));
            Order saved = orderService.cancelOrder(order.getId(), request.getCancelReason());
            responseObserver.onNext(toAdminResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to cancel order admin {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void bulkUpdateOrderStatus(BulkUpdateOrderStatusRequest request,
                                      StreamObserver<BulkUpdateOrderStatusResponse> responseObserver) {
        try {
            BulkUpdateOrderStatusResponse.Builder builder = BulkUpdateOrderStatusResponse.newBuilder();
            for (Long id : request.getIdsList()) {
                try {
                    Order order = orderRepository.findById(id).orElse(null);
                    if (order != null) {
                        order.setStatus(request.getStatus());
                        Order saved = orderRepository.save(order);
                        builder.addOrders(toAdminResponse(saved));
                    }
                } catch (Exception ex) {
                    log.warn("Failed to update order status for {}", id, ex);
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to bulk update order status", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void setRiskDecision(SetRiskDecisionRequest request,
                                StreamObserver<OrderAdminResponse> responseObserver) {
        try {
            Order order = orderRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getId()));
            Order saved = orderService.setRiskDecision(order.getId(), request.getDecision(), request.getReason());
            responseObserver.onNext(toAdminResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to set risk decision for {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void setEcomDecision(SetEcomDecisionAdminRequest request,
                                StreamObserver<OrderAdminResponse> responseObserver) {
        try {
            Order order = orderRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Order not found: " + request.getId()));
            Order saved = orderService.ecomDecision(order.getId(), request.getDecision(), request.getComment());
            responseObserver.onNext(toAdminResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to set ecom decision for {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private OrderAdminResponse toAdminResponse(Order order) {
        OrderAdminResponse.Builder builder = OrderAdminResponse.newBuilder()
                .setId(order.getId() != null ? order.getId() : 0L)
                .setOrderNo(order.getOrderNo() != null ? order.getOrderNo() : "")
                .setStatus(order.getStatus() != null ? order.getStatus() : "")
                .setCustomerId(order.getCustomerId() != null ? order.getCustomerId() : 0L)
                .setTotalAmount(order.getTotalAmount() != null ? order.getTotalAmount().toPlainString() : "")
                .setCurrency(order.getCurrency() != null ? order.getCurrency() : "")
                .setChannel(order.getChannel() != null ? order.getChannel() : "")
                .setRiskDecision(order.getRiskDecision() != null ? order.getRiskDecision() : "")
                .setRiskReason(order.getRiskReviewer() != null ? order.getRiskReviewer() : "")
                .setEcomDecision(order.getEcomManagerDecision() != null ? order.getEcomManagerDecision() : "")
                .setEcomComment(order.getEcomManagerComment() != null ? order.getEcomManagerComment() : "")
                .setCancelReason("");
        if (order.getCreatedAt() != null) {
            builder.setCreatedAt(order.getCreatedAt().toString());
        }
        if (order.getUpdatedAt() != null) {
            builder.setUpdatedAt(order.getUpdatedAt().toString());
        }
        return builder.build();
    }

    private OrderAdminItem toAdminItem(OrderItem item) {
        return OrderAdminItem.newBuilder()
                .setId(item.getId() != null ? item.getId() : 0L)
                .setSku(item.getSkuId() != null ? item.getSkuId() : "")
                .setName(item.getSkuNameSnapshot() != null ? item.getSkuNameSnapshot() : "")
                .setQuantity(item.getQty() != null ? item.getQty() : 0)
                .setUnitPrice(item.getPriceSnapshot() != null ? item.getPriceSnapshot().toPlainString() : "")
                .setLineTotal(item.getLineTotal() != null ? item.getLineTotal().toPlainString() : "")
                .setCurrency(item.getCurrency() != null ? item.getCurrency() : "")
                .build();
    }

    private OrderAdminStatusHistory toAdminStatusHistory(OrderStatusHistory h) {
        OrderAdminStatusHistory.Builder builder = OrderAdminStatusHistory.newBuilder()
                .setId(h.getId() != null ? h.getId() : 0L)
                .setFromStatus(h.getFromStatus() != null ? h.getFromStatus() : "")
                .setToStatus(h.getToStatus() != null ? h.getToStatus() : "")
                .setChangedBy(h.getChangedBy() != null ? h.getChangedBy() : "")
                .setReason(h.getReason() != null ? h.getReason() : "");
        if (h.getCreatedAt() != null) {
            builder.setCreatedAt(h.getCreatedAt().toString());
        }
        return builder.build();
    }
}
