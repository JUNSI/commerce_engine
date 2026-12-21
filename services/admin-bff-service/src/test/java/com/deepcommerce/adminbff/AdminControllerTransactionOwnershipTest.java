package com.deepcommerce.adminbff;

import com.deepcommerce.adminbff.adapter.web.AdminController;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.domain.entity.PaymentRepository;
import com.deepcommerce.adminbff.infrastructure.client.OrderAdminClient;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-13 S-slice: Admin BFF order commands must fail when Commerce is unavailable and
 * must never write order/payment state to the admin database.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminControllerTransactionOwnershipTest {

    static {
        if (System.getProperty("ce.auth.config.key") == null) {
            System.setProperty("ce.auth.config.key", "admin-bff-test-config-key");
        }
    }

    @MockBean private OrderServiceClient orderServiceClient;
    @MockBean private OrderAdminClient orderAdminClient;

    @Autowired private AdminController controller;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;

    @Test
    void orderCommandsFailClosedAndNeverWriteAdminLegacyTablesWhenCommerceIsDown() {
        when(orderServiceClient.confirmOrder(anyLong())).thenReturn(null);
        when(orderServiceClient.cancelOrder(anyLong(), anyString())).thenReturn(null);

        long orderCount = orderRepository.count();
        long paymentCount = paymentRepository.count();
        List<OrderEntity> before = orderRepository.findAll();
        Map<Long, String> statusesBefore = before.stream()
            .collect(java.util.stream.Collectors.toMap(OrderEntity::getId, OrderEntity::getStatus));

        ResponseStatusException confirmError = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.confirmOrder(1L));
        assertThat(confirmError.getStatusCode().value()).isEqualTo(503);

        ResponseStatusException cancelError = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.cancelOrder(1L, Map.of("reason", "test")));
        assertThat(cancelError.getStatusCode().value()).isEqualTo(503);

        ResponseStatusException batchConfirmError = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.batchConfirmOrders(List.of(1L)));
        assertThat(batchConfirmError.getStatusCode().value()).isEqualTo(503);

        ResponseStatusException batchCancelError = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.batchCancelOrders(Map.of("ids", List.of(1), "reason", "test")));
        assertThat(batchCancelError.getStatusCode().value()).isEqualTo(503);

        verify(orderAdminClient, never()).bulkUpdateOrderStatus(any(), anyString());
        verify(orderAdminClient, never()).cancelOrderAdmin(anyLong(), any());

        assertThat(orderRepository.count()).isEqualTo(orderCount);
        assertThat(paymentRepository.count()).isEqualTo(paymentCount);
        Map<Long, String> statusesAfter = orderRepository.findAll().stream()
            .collect(java.util.stream.Collectors.toMap(OrderEntity::getId, OrderEntity::getStatus));
        assertThat(statusesAfter).isEqualTo(statusesBefore);
    }

    @Test
    void batchOrderCommandsProxyEachIdToCommerceWithoutLegacyWrites() {
        when(orderServiceClient.confirmOrder(11L)).thenReturn(Map.of("data", Map.of(
                "id", 11, "orderNo", "ORD-BATCH-11", "status", "CONFIRMED",
                "totalAmount", 100.0, "currency", "CNY")));
        when(orderServiceClient.confirmOrder(12L)).thenReturn(Map.of("data", Map.of(
                "id", 12, "orderNo", "ORD-BATCH-12", "status", "CONFIRMED",
                "totalAmount", 200.0, "currency", "CNY")));
        when(orderServiceClient.cancelOrder(13L, "bulk reason")).thenReturn(Map.of("data", Map.of(
                "id", 13, "orderNo", "ORD-BATCH-13", "status", "CANCELLED",
                "totalAmount", 300.0, "currency", "CNY")));

        var confirmed = controller.batchConfirmOrders(List.of(11L, 12L));
        assertThat(confirmed.getData()).hasSize(2);
        assertThat(confirmed.getData()).extracting(dto -> dto.orderNo())
                .containsExactly("ORD-BATCH-11", "ORD-BATCH-12");

        var cancelled = controller.batchCancelOrders(Map.of("ids", List.of(13), "reason", "bulk reason"));
        assertThat(cancelled.getData()).hasSize(1);
        assertThat(cancelled.getData().get(0).status()).isEqualTo("CANCELLED");

        verify(orderServiceClient).confirmOrder(11L);
        verify(orderServiceClient).confirmOrder(12L);
        verify(orderServiceClient).cancelOrder(13L, "bulk reason");
        verify(orderAdminClient, never()).bulkUpdateOrderStatus(any(), anyString());
        verify(orderAdminClient, never()).cancelOrderAdmin(anyLong(), any());
    }

    @Test
    void legacyAdminPaymentAndDirectOrderBypassesAreRetired() {
        ResponseStatusException createOrder = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.createOrder(Map.of("amount", 10)));
        assertThat(createOrder.getStatusCode().value()).isEqualTo(410);

        ResponseStatusException pay = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.payOrder(1L));
        assertThat(pay.getStatusCode().value()).isEqualTo(409);

        ResponseStatusException payCreate = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.createPayment(Map.of("orderNo", "X")));
        assertThat(payCreate.getStatusCode().value()).isEqualTo(410);

        ResponseStatusException callback = org.junit.jupiter.api.Assertions.assertThrows(
            ResponseStatusException.class, () -> controller.callbackPayment(1L, Map.of("result", "SUCCESS")));
        assertThat(callback.getStatusCode().value()).isEqualTo(410);
    }

    @Test
    void successfulRemoteCancelDoesNotRewriteLocalLegacyOrder() {
        when(orderServiceClient.cancelOrder(anyLong(), anyString()))
            .thenReturn(Map.of("data", Map.of(
                "id", 1, "orderNo", "ORD-REMOTE-1", "status", "CANCELLED",
                "totalAmount", 10.0, "currency", "CNY")));
        long orderCount = orderRepository.count();
        Map<Long, String> statusesBefore = orderRepository.findAll().stream()
            .collect(java.util.stream.Collectors.toMap(OrderEntity::getId, OrderEntity::getStatus));

        var result = controller.cancelOrder(1L, Map.of("reason", "remote cancelled"));
        assertThat(result.getData().status()).isEqualTo("CANCELLED");
        assertThat(orderRepository.count()).isEqualTo(orderCount);
        assertThat(orderRepository.findAll().stream()
            .collect(java.util.stream.Collectors.toMap(OrderEntity::getId, OrderEntity::getStatus)))
            .isEqualTo(statusesBefore);
    }
}
