package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.order.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class OrderAdminGrpcTest extends AdminGrpcContract<OrderAdminClient> {
    OrderAdminGrpcTest() {
        super(new OrderAdminClient(), OrderAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listOrdersAdmin() throws IOException {
        var request = ListOrdersAdminRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setCustomerId("C-7").setOrderNo("ORD-431").build();
        var first = OrderAdminResponse.newBuilder().setId(431L).build();
        var second = OrderAdminResponse.newBuilder().setId(207L).build();
        var reply = ListOrdersAdminResponse.newBuilder()
                .addOrders(first).addOrders(second).build();
        check(OrderAdminServiceGrpc.getListOrdersAdminMethod(), request, reply,
                () -> client.listOrdersAdmin(3, 17, "OPEN", "C-7", "ORD-431"),
                List.of(first, second), List.of());
    }

    @Test
    void getOrderAdmin() throws IOException {
        var request = GetOrderAdminRequest.newBuilder().setId(431L).build();
        var reply = OrderAdminDetail.newBuilder().setId(431L).build();
        check(OrderAdminServiceGrpc.getGetOrderAdminMethod(), request, reply,
                () -> client.getOrderAdmin(431L),
                reply, null);
    }

    @Test
    void getOrderItems() throws IOException {
        var request = GetOrderItemsRequest.newBuilder().setOrderId(431L).build();
        var first = OrderAdminItem.newBuilder().setId(431L).build();
        var second = OrderAdminItem.newBuilder().setId(207L).build();
        var reply = GetOrderItemsResponse.newBuilder()
                .addItems(first).addItems(second).build();
        check(OrderAdminServiceGrpc.getGetOrderItemsMethod(), request, reply,
                () -> client.getOrderItems(431L),
                List.of(first, second), List.of());
    }

    @Test
    void getOrderStatusHistory() throws IOException {
        var request = GetOrderStatusHistoryRequest.newBuilder().setOrderId(431L).build();
        var first = OrderAdminStatusHistory.newBuilder().setId(431L).build();
        var second = OrderAdminStatusHistory.newBuilder().setId(207L).build();
        var reply = GetOrderStatusHistoryResponse.newBuilder()
                .addHistory(first).addHistory(second).build();
        check(OrderAdminServiceGrpc.getGetOrderStatusHistoryMethod(), request, reply,
                () -> client.getOrderStatusHistory(431L),
                List.of(first, second), List.of());
    }

    @Test
    void updateOrderAdmin() throws IOException {
        var request = UpdateOrderAdminRequest.newBuilder().setId(431L)
                .setShippingAddress("shipping-address-31").setBillingAddress("billing-address-31")
                .setRequestedDeliveryDate("requested-delivery-date-31").build();
        var reply = OrderAdminResponse.newBuilder().setId(431L).build();
        check(OrderAdminServiceGrpc.getUpdateOrderAdminMethod(), request, reply,
                () -> client.updateOrderAdmin(request),
                reply, null);
    }

    @Test
    void cancelOrderAdmin() throws IOException {
        var request = CancelOrderAdminRequest.newBuilder().setId(431L)
                .setCancelReason("cancel-reason-31").build();
        var reply = OrderAdminResponse.newBuilder().setId(431L).build();
        check(OrderAdminServiceGrpc.getCancelOrderAdminMethod(), request, reply,
                () -> client.cancelOrderAdmin(431L, "cancel-reason-31"),
                reply, null);
    }

    @Test
    void bulkUpdateOrderStatus() throws IOException {
        var request = BulkUpdateOrderStatusRequest.newBuilder().addAllIds(List.of(431L, 207L))
                .setStatus("OPEN").build();
        var first = OrderAdminResponse.newBuilder().setId(431L).build();
        var second = OrderAdminResponse.newBuilder().setId(207L).build();
        var reply = BulkUpdateOrderStatusResponse.newBuilder()
                .addOrders(first).addOrders(second).build();
        check(OrderAdminServiceGrpc.getBulkUpdateOrderStatusMethod(), request, reply,
                () -> client.bulkUpdateOrderStatus(List.of(431L, 207L), "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void setRiskDecision() throws IOException {
        var request = SetRiskDecisionRequest.newBuilder().setId(431L).setDecision("REVIEW")
                .setReason("reason-31").build();
        var reply = OrderAdminResponse.newBuilder().setId(431L).build();
        check(OrderAdminServiceGrpc.getSetRiskDecisionMethod(), request, reply,
                () -> client.setRiskDecision(431L, "REVIEW", "reason-31"),
                reply, null);
    }

    @Test
    void setEcomDecision() throws IOException {
        var request = SetEcomDecisionAdminRequest.newBuilder().setId(431L).setDecision("REVIEW")
                .setComment("comment-31").build();
        var reply = OrderAdminResponse.newBuilder().setId(431L).build();
        check(OrderAdminServiceGrpc.getSetEcomDecisionMethod(), request, reply,
                () -> client.setEcomDecision(431L, "REVIEW", "comment-31"),
                reply, null);
    }
}
