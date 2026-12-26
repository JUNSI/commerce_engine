package com.deepcommerce.payment;

import com.deepcommerce.payment.adapter.amqp.PaymentEventPublisher;
import com.deepcommerce.payment.adapter.web.PaymentController;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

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
        verify(channel, only()).refund(any(), eq(amount), eq("return"), anyString());
    }

    @Test
    void secondRequestCannotReachChannelWhileFirstIsInFlight() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(channel.refund(any(), any(), any(), anyString())).thenAnswer(inv -> {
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
            verify(channel, only()).refund(any(), eq(amount), eq("return"), anyString());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void localRollbackAfterProviderSuccessDoesNotAuthorizeRetry() {
        when(channel.refund(any(), any(), any(), anyString())).thenReturn(confirmed());
        doThrow(new IllegalStateException("outbox unavailable"))
                .when(events).publishPaymentRefunded(any(), any(), any());
        assertThatThrownBy(this::submit).isInstanceOf(IllegalStateException.class)
                .hasMessage("outbox unavailable");
        assertReserved();
    }

    @Test
    void timeoutAndLatePaymentStatusResetCannotReleasePendingRefund() {
        when(channel.refund(any(), any(), any(), anyString())).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(this::submit).hasMessage("timeout");
        assertReserved();
        Payment stale = payments.findById(id).orElseThrow();
        stale.setStatus("SUCCESS");
        payments.saveAndFlush(stale);
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        verify(channel, only()).refund(any(), eq(amount), eq("return"), anyString());
        verifyNoInteractions(events);
    }

    @Test
    void mismatchedSuccessRemainsUnresolved() {
        Refund response = confirmed();
        response.setAmount(BigDecimal.ONE);
        when(channel.refund(any(), any(), any(), anyString())).thenReturn(response);
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        assertReserved();
        verifyNoInteractions(events);
    }

    private Refund keyed(String key, String value) {
        return service.refund(id, new BigDecimal(value), "return", key);
    }

    private void respond(String status) {
        doAnswer(inv -> {
            var response = confirmed();
            response.setStatus(status);
            response.setAmount(inv.getArgument(1));
            response.setRefundNo(inv.getArgument(3));
            return response;
        }).when(channel).refund(any(), any(), any(), anyString());
    }

    @Test
    void replayReturnsOriginalReceiptAndDifferentKeySpendsOnlyRemainingBalance() {
        respond("SUCCESS");
        var first = keyed("a", "30.00");
        assertThat(keyed("a", "30").getId()).isEqualTo(first.getId());
        assertThatThrownBy(() -> keyed("a", "31")).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> service.refund(id, new BigDecimal("30"), "different", "a"))
                .isInstanceOf(DcException.class);
        var second = keyed("b", "30.00");
        assertThat(second.getRefundNo()).isNotEqualTo(first.getRefundNo());
        assertThatThrownBy(() -> keyed("c", "40.01")).isInstanceOf(DcException.class);
        assertThat(refunds.findByPaymentId(id)).hasSize(2);
        verify(channel).refund(any(), eq(new BigDecimal("30.00")), eq("return"), eq(first.getRefundNo()));
        verify(channel).refund(any(), eq(new BigDecimal("30.00")), eq("return"), eq(second.getRefundNo()));
        verifyNoMoreInteractions(channel);
        verify(events, times(2)).publishPaymentRefunded(any(), any(), any());
        keyed("c", "40");
        assertThat(payments.findById(id).orElseThrow().getStatus()).isEqualTo("REFUNDED");
        assertThat(keyed("a", "30").getRefundNo()).isEqualTo(first.getRefundNo());
        verify(channel, times(3)).refund(any(), any(), any(), anyString());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void correlatedRejectionRestoresPriorBalanceAndAllowsNewCommand(boolean partial) {
        if (partial) {
            respond("SUCCESS");
            keyed("prior", "40");
        }
        respond("FAILED");
        var rejected = keyed("denied", "60");
        assertThat(rejected.getStatus()).isEqualTo("FAILED");
        assertThat(payments.findById(id).orElseThrow().getStatus())
                .isEqualTo(partial ? "PARTIAL_REFUNDED" : "SUCCESS");
        assertThat(keyed("denied", "60").getId()).isEqualTo(rejected.getId());
        verify(events, never()).publishPaymentRefunded(any(), eq(rejected.getRefundNo()), any());
        respond("SUCCESS");
        keyed("new", partial ? "60" : "100");
        assertThat(payments.findById(id).orElseThrow().getStatus()).isEqualTo("REFUNDED");
        verify(channel, times(partial ? 3 : 2)).refund(any(), any(), any(), anyString());
    }

    @Test
    void timeoutRetainsOriginalNumberAndOnlyAllowsReadingPendingReceipt() {
        when(channel.refund(any(), any(), any(), anyString())).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> keyed("a", "30")).hasMessage("timeout");
        var retained = keyed("a", "30");
        assertThat(retained.getStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> keyed("b", "30")).isInstanceOf(DcException.class);
        verify(channel, only()).refund(any(), any(), eq("return"), eq(retained.getRefundNo()));
        verifyNoInteractions(events);
    }

    @Test
    void rejectionWithoutReservationNumberCannotReleaseFunds() {
        Refund unknown = confirmed();
        unknown.setStatus("FAILED");
        when(channel.refund(any(), any(), any(), anyString())).thenReturn(unknown);
        assertThat(submit().getStatus()).isEqualTo("PENDING");
        assertThat(payments.findById(id).orElseThrow().getStatus()).isEqualTo("REFUNDING");
        assertThatThrownBy(this::submit).isInstanceOf(DcException.class);
        verify(channel, only()).refund(any(), any(), any(), anyString());
    }

    @Test
    void httpRetriesRecoverTheCommittedReceiptAndPublishOnlyOncePerKey() throws Exception {
        var mvc = standaloneSetup(new PaymentController(service)).build();
        var url = "/api/v1/payments/{id}/refund";
        String body = """
                {"amount":30.00,"reason":"return"}
                """;
        mvc.perform(post(url, id).contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        assertThat(refunds.findByPaymentId(id)).isEmpty();
        verifyNoInteractions(channel, events);
        respond("SUCCESS");
        var mapper = new ObjectMapper();
        var numbers = new java.util.ArrayList<String>();
        for (String key : java.util.List.of("first", "first", "second")) {
            var response = mvc.perform(post(url, id).header("Idempotency-Key", key)
                            .contentType("application/json").content(body))
                    .andExpect(status().isOk()).andReturn().getResponse();
            var data = mapper.readTree(response.getContentAsByteArray()).path("data");
            assertThat(data.path("status").asText()).isEqualTo("SUCCESS");
            assertThat(data.path("paymentId").asLong()).isEqualTo(id);
            assertThat(data.path("amount").decimalValue()).isEqualByComparingTo("30");
            numbers.add(data.path("refundNo").asText());
        }
        assertThat(numbers.get(0)).isNotBlank().isEqualTo(numbers.get(1)).isNotEqualTo(numbers.get(2));
        var rows = refunds.findByPaymentId(id);
        assertThat(rows).hasSize(2);
        assertThat(rows.stream().map(Refund::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("60.00");
        for (Refund row : rows) {
            verify(channel).refund(any(), any(), eq("return"), eq(row.getRefundNo()));
            verify(events).publishRefundRequested(any(), eq(row.getRefundNo()), any(), eq("alipay"));
            verify(events).publishPaymentRefunded(any(), eq(row.getRefundNo()), any());
        }
        verifyNoMoreInteractions(channel, events);
    }
}
