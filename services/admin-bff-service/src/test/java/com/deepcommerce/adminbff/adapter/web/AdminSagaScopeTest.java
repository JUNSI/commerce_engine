package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.SagaService;
import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:admin_saga_scope;MODE=MySQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Transactional
class AdminSagaScopeTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired AdminController controller;
    @Autowired SagaService service;
    @Autowired OrderRepository orders;
    @Autowired OrderItemRepository items;
    @Autowired StockRepository stocks;
    @Autowired PaymentRepository payments;
    @Autowired SagaInstanceRepository sagas;
    @Autowired SagaStepLogRepository logs;

    @BeforeEach
    void signIn() {
        UserContext.set(UserContext.builder().userId("reviewer-1").channelScope(Set.of("TEST_WEB")).build());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    private OrderEntity order(String number, String channel) {
        var order = new OrderEntity();
        order.setOrderNo(number);
        order.setChannel(channel);
        order.setStatus("DRAFT");
        return orders.save(order);
    }

    private SagaInstance saga(String number, String status) {
        var saga = new SagaInstance();
        saga.setOrderNo(number);
        saga.setSagaType("ORDER_CHECKOUT");
        saga.setSagaName("Synthetic checkout");
        saga.setStatus(status);
        saga.setCurrentStepIndex(1);
        return sagas.save(saga);
    }

    @ParameterizedTest
    @ValueSource(strings = {"checkout", "return", "exchange", "cancel", "resume", "callback"})
    void deniedBeforeTransitionOrStateDisclosure(String operation) {
        var foreign = order("foreign", "TEST_STORE");
        var existing = saga("foreign", "COMPLETED");
        long before = sagas.count();
        long steps = logs.count();
        assertThatThrownBy(() -> {
            switch (operation) {
                case "checkout" -> service.startOrderSaga(foreign.getId());
                case "return" -> service.startReturnSaga(foreign.getId(), "test");
                case "exchange" -> service.startExchangeSaga(foreign.getId(), "test");
                case "cancel" -> service.startCancelSaga(foreign.getId(), "test");
                case "resume" -> service.resumeSagaAfterReview(existing.getId(), true, "test");
                case "callback" -> service.handlePaymentCallback("foreign", true);
                default -> throw new AssertionError(operation);
            }
        }).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(e.getReason()).isEqualTo("Order not found");
        });
        assertThat(sagas.count()).isEqualTo(before);
        assertThat(logs.count()).isEqualTo(steps);
        assertThat(foreign.getStatus()).isEqualTo("DRAFT");
    }

    @Test
    void filterBeforePagingAndTraceLimitAndDenyMissingLinks() {
        order("allowed", "TEST_WEB");
        var visible = saga("allowed", "RUNNING");
        order("foreign", "TEST_STORE");
        for (int i = 0; i < 21; i++) saga("foreign", "RUNNING");
        var missing = saga("no-order", "RUNNING");
        assertThat(controller.listSagas(0, 1, null).getData().getTotal()).isOne();
        assertThat(controller.listSagas(0, 1, "RUNNING").getData().getData())
                .extracting(AdminController.SagaInstanceDto::id).containsExactly(visible.getId());
        assertThat(controller.getSaga(visible.getId()).getData().saga().orderNo()).isEqualTo("allowed");
        assertThat(controller.getSagasByOrder("allowed", 0, 10).getData().getTotal()).isOne();
        assertThat(controller.getSagasByOrder("foreign", 0, 10).getData().getTotal()).isZero();
        assertThat(controller.getAvTraces(0, 10).getData().getData())
                .extracting(AdminController.AvTraceSpanDto::id).containsExactly("saga-" + visible.getId());
        assertThatThrownBy(() -> controller.getSaga(missing.getId())).isInstanceOfSatisfying(
                ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        UserContext.clear();
        assertThat(controller.listSagas(0, 10, null).getData().getTotal()).isZero();
        assertThat(controller.getAvTraces(0, 10).getData().getTotal()).isZero();
    }

    @Test
    void permittedCancellationStoresTheOrderLinkAndSteps() {
        var local = order("allowed", "TEST_WEB");
        var result = controller.startCancelSaga(local.getId(), Map.of("reason", "requested")).getData();
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(local.getStatus()).isEqualTo("CANCELLED");
        assertThat(controller.getSaga(result.id()).getData().steps()).hasSize(3);
    }

    @Test
    void reviewUsesAuthenticatedActorRatherThanRequestField() {
        var local = order("allowed", "TEST_WEB");
        var paused = saga("allowed", "PAUSED_REVIEW");
        controller.resumeSaga(paused.getId(), Map.of("approved", false, "reviewer", "forged"));
        assertThat(local.getRiskReason()).isEqualTo("Rejected by reviewer-1");
        assertThat(paused.getStatus()).isEqualTo("COMPENSATED");
    }

    @Test
    void invalidDecisionsDoNotBecomePaymentSuccessOrReviewRejection() {
        order("allowed", "TEST_WEB");
        var current = saga("allowed", "PAUSED_REVIEW");
        assertThatThrownBy(() -> controller.resumeSaga(current.getId(), Map.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> controller.sagaPaymentCallback("allowed", Map.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> controller.sagaPaymentCallback("allowed", Map.of("result", "UNKNOWN")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(current.getStatus()).isEqualTo("PAUSED_REVIEW");
    }

    private OrderEntity delivered() {
        var local = order("allowed", "TEST_WEB");
        local.setStatus("DELIVERED");
        var item = new OrderItem();
        item.setName("Synthetic line");
        item.setOrderId(local.getId());
        item.setSku("test-exchange");
        item.setQuantity(1);
        item.setCurrency("CNY");
        items.save(item);
        return local;
    }

    @Test
    void replacementRetainsTheOriginalChannelAndLine() {
        var local = delivered();
        var stock = new Stock();
        stock.setSku("test-exchange");
        stock.setWarehouseCode("test");
        stock.setAvailableQty(1);
        stock.setReservedQty(0);
        stocks.save(stock);
        var result = controller.startExchangeSaga(local.getId(), Map.of()).getData();
        assertThat(result.status()).isEqualTo("COMPLETED");
        var replacement = orders.findByOrderNo("EX-allowed").orElseThrow();
        assertThat(replacement.getChannel()).isEqualTo("TEST_WEB");
        assertThat(items.findByOrderId(replacement.getId())).singleElement().satisfies(line -> {
            assertThat(line.getName()).isEqualTo("Synthetic line");
            assertThat(line.getCurrency()).isEqualTo("CNY");
        });
    }

    @Test
    void authorizedReturnChangesOnlyMatchingPayment() {
        var local = delivered();
        var own = payment("allowed");
        order("foreign", "TEST_STORE");
        var other = payment("foreign");
        var result = controller.startReturnSaga(local.getId(), Map.of()).getData();
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(local.getStatus()).isEqualTo("RETURNED");
        assertThat(own.getStatus()).isEqualTo("REFUNDING");
        assertThat(other.getStatus()).isEqualTo("SUCCESS");
    }

    private Payment payment(String number) {
        var payment = new Payment();
        payment.setOrderNo(number);
        payment.setPaymentNo("payment-" + number);
        payment.setAmount(java.math.BigDecimal.ONE);
        payment.setCurrency("CNY");
        payment.setStatus("SUCCESS");
        return payments.save(payment);
    }
}
