package com.deepcommerce.payment;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.application.channel.PaymentChannel;
import com.deepcommerce.payment.application.channel.PaymentChannelRegistry;
import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.RefundRepository;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PaymentService.class, ObjectMapper.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RefundReservationTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }

    @Autowired PaymentService service;
    @Autowired PaymentRepository payments;
    @Autowired RefundRepository refunds;
    @MockBean PaymentChannelRegistry registry;
    @MockBean PaymentEventPublisher events;

    private final PaymentChannel channel = mock(PaymentChannel.class);
    private final BigDecimal amount = new BigDecimal("60.00");
    private Long id;

    @BeforeEach
    void paid() {
        Payment payment = new Payment();
        String number = UUID.randomUUID().toString().replace("-", "");
        payment.setPaymentNo(number);
        payment.setOrderNo(number);
        payment.setOrderId(42L);
        payment.setChannel("alipay");
        payment.setAmount(new BigDecimal("100.00"));
        payment.setCurrency("CNY");
        payment.setStatus("SUCCESS");
        id = payments.saveAndFlush(payment).getId();
        when(registry.get("alipay")).thenReturn(channel);
    }

    private Refund submit() {
        return service.refund(id, amount, "return");
    }

    private Refund confirmed() {
        var response = new Refund();
        response.setStatus("SUCCESS");
        response.setAmount(amount);
        response.setPaymentId(id);
        response.setCurrency("CNY");
        response.setThirdPartyRefundId("psp-1");
        return response;
    }

    private void assertReserved() {
        assertThat(payments.findById(id).orElseThrow().getStatus()).isEqualTo("REFUNDING");
        assertThat(refunds.findByPaymentId(id)).singleElement().satisfies(row -> {
            assertThat(row.getAmount()).isEqualByComparingTo(amount);
            assertThat(row.getStatus()).isEqualTo("PENDING");
            assertThat(row.getThirdPartyRefundId()).isNull();
            assertThat(row.getRefundNo()).isNotBlank();
        });
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        verify(channel, only()).refund(any(), eq(amount), eq("return"));
    }

    @Test
    void secondRequestCannotReachChannelWhileFirstIsInFlight() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(channel.refund(any(), any(), any())).thenAnswer(inv -> {
            entered.countDown();
            assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
            return confirmed();
        });
        var executor = Executors.newSingleThreadExecutor();
        try {
            var first = executor.submit(this::submit);
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            assertReserved();
            release.countDown();
            var receipt = first.get(10, TimeUnit.SECONDS);
            assertThat(payments.findById(id).orElseThrow().getStatus()).isEqualTo("PARTIAL_REFUNDED");
            assertThat(refunds.findByPaymentId(id)).singleElement().satisfies(row -> {
                assertThat(row.getRefundNo()).isEqualTo(receipt.getRefundNo());
                assertThat(row.getStatus()).isEqualTo("SUCCESS");
                assertThat(row.getThirdPartyRefundId()).isEqualTo("psp-1");
            });
            assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
            verify(channel, only()).refund(any(), eq(amount), eq("return"));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void localRollbackAfterProviderSuccessDoesNotAuthorizeRetry() {
        when(channel.refund(any(), any(), any())).thenReturn(confirmed());
        doThrow(new IllegalStateException("outbox unavailable"))
                .when(events).publishPaymentRefunded(any(), any(), any());
        assertThatThrownBy(this::submit).isInstanceOf(IllegalStateException.class)
                .hasMessage("outbox unavailable");
        assertReserved();
    }

    @Test
    void timeoutAndLatePaymentStatusResetCannotReleasePendingRefund() {
        when(channel.refund(any(), any(), any())).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(this::submit).hasMessage("timeout");
        assertReserved();
        Payment stale = payments.findById(id).orElseThrow();
        stale.setStatus("SUCCESS");
        payments.saveAndFlush(stale);
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        verify(channel, only()).refund(any(), eq(amount), eq("return"));
        verifyNoInteractions(events);
    }

    @Test
    void mismatchedSuccessRemainsUnresolved() {
        Refund response = confirmed();
        response.setAmount(BigDecimal.ONE);
        when(channel.refund(any(), any(), any())).thenReturn(response);
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        assertReserved();
        verifyNoInteractions(events);
    }
}
