package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.order.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class OrderAdminClient {

    @GrpcClient("order-service")
    private OrderAdminServiceGrpc.OrderAdminServiceBlockingStub orderStub;

    public List<OrderAdminResponse> listOrdersAdmin(int page, int size, String status, String customerId, String orderNo) {
        try {
            ListOrdersAdminRequest.Builder builder = ListOrdersAdminRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (customerId != null) builder.setCustomerId(customerId);
            if (orderNo != null) builder.setOrderNo(orderNo);
            return orderStub.listOrdersAdmin(builder.build()).getOrdersList();
        } catch (Exception e) {
            log.warn("Failed to list orders admin: {}", e.getMessage());
            return List.of();
        }
    }

    public OrderAdminDetail getOrderAdmin(Long id) {
        try {
            GetOrderAdminRequest req = GetOrderAdminRequest.newBuilder().setId(id).build();
            return orderStub.getOrderAdmin(req);
        } catch (Exception e) {
            log.warn("Failed to get order admin: {}", e.getMessage());
            return null;
        }
    }

    public List<OrderAdminItem> getOrderItems(Long orderId) {
        try {
            GetOrderItemsRequest req = GetOrderItemsRequest.newBuilder().setOrderId(orderId).build();
            return orderStub.getOrderItems(req).getItemsList();
        } catch (Exception e) {
            log.warn("Failed to get order items: {}", e.getMessage());
            return List.of();
        }
    }

    public List<OrderAdminStatusHistory> getOrderStatusHistory(Long orderId) {
        try {
            GetOrderStatusHistoryRequest req = GetOrderStatusHistoryRequest.newBuilder().setOrderId(orderId).build();
            return orderStub.getOrderStatusHistory(req).getHistoryList();
        } catch (Exception e) {
            log.warn("Failed to get order status history: {}", e.getMessage());
            return List.of();
        }
    }

    public OrderAdminResponse updateOrderAdmin(UpdateOrderAdminRequest req) {
        try {
            return orderStub.updateOrderAdmin(req);
        } catch (Exception e) {
            log.warn("Failed to update order admin: {}", e.getMessage());
            return null;
        }
    }

    public OrderAdminResponse cancelOrderAdmin(Long id, String cancelReason) {
        try {
            CancelOrderAdminRequest req = CancelOrderAdminRequest.newBuilder()
                    .setId(id)
                    .setCancelReason(cancelReason != null ? cancelReason : "")
                    .build();
            return orderStub.cancelOrderAdmin(req);
        } catch (Exception e) {
            log.warn("Failed to cancel order admin: {}", e.getMessage());
            return null;
        }
    }

    public List<OrderAdminResponse> bulkUpdateOrderStatus(List<Long> ids, String status) {
        try {
            BulkUpdateOrderStatusRequest req = BulkUpdateOrderStatusRequest.newBuilder()
                    .addAllIds(ids)
                    .setStatus(status)
                    .build();
            return orderStub.bulkUpdateOrderStatus(req).getOrdersList();
        } catch (Exception e) {
            log.warn("Failed to bulk update order status: {}", e.getMessage());
            return List.of();
        }
    }

    public OrderAdminResponse setRiskDecision(Long id, String decision, String reason) {
        try {
            SetRiskDecisionRequest req = SetRiskDecisionRequest.newBuilder()
                    .setId(id)
                    .setDecision(decision)
                    .setReason(reason != null ? reason : "")
                    .build();
            return orderStub.setRiskDecision(req);
        } catch (Exception e) {
            log.warn("Failed to set risk decision: {}", e.getMessage());
            return null;
        }
    }

    public OrderAdminResponse setEcomDecision(Long id, String decision, String comment) {
        try {
            SetEcomDecisionAdminRequest req = SetEcomDecisionAdminRequest.newBuilder()
                    .setId(id)
                    .setDecision(decision)
                    .setComment(comment != null ? comment : "")
                    .build();
            return orderStub.setEcomDecision(req);
        } catch (Exception e) {
            log.warn("Failed to set ecom decision: {}", e.getMessage());
            return null;
        }
    }
}
